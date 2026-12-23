/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;

import static org.lwjgl.vulkan.KHRExternalSemaphoreWin32.VK_KHR_EXTERNAL_SEMAPHORE_WIN32_EXTENSION_NAME;
import static org.lwjgl.vulkan.KHRExternalSemaphoreWin32.vkImportSemaphoreWin32HandleKHR;
import static org.lwjgl.vulkan.VK10.*;
import static org.lwjgl.vulkan.VK11.VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_OPAQUE_WIN32_BIT;
import static org.lwjgl.vulkan.VK11.vkGetPhysicalDeviceProperties2;
import static org.lwjgl.vulkan.VK12.*;

/**
 * Waits on and signals Remix's interop timeline semaphores from the CPU, through a private
 * Vulkan device on the GL context's GPU, for GL drivers without
 * {@code GL_NV_timeline_semaphore} (AMD, Intel). Their GL cannot import a Vulkan timeline
 * semaphore, so the render thread blocks until Remix has rendered, and the caller finishes
 * its GL work before signalling Remix.
 */
final class VulkanTimelineSync implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VulkanTimelineSync.class);
    /** A Remix frame never takes this long; a longer wait means the signal will not come. */
    private static final long WAIT_TIMEOUT_NANOS = 5_000_000_000L;

    private VkInstance instance;
    private VkDevice device;
    private long dxvkDone;
    private long clientDone;

    /**
     * @param glDeviceUuid the GL context's {@code GL_DEVICE_UUID_EXT}, to pick the same GPU,
     *                     or null to take the first discrete GPU
     */
    VulkanTimelineSync(long dxvkDoneHandle, long clientDoneHandle, ByteBuffer glDeviceUuid) {
        try {
            createDevice(glDeviceUuid);
            dxvkDone = importTimeline(dxvkDoneHandle, "dxvkDoneSemaphore_Handle");
            clientDone = importTimeline(clientDoneHandle, "clientDoneSemaphore_Handle");
        } catch (RuntimeException exception) {
            close();
            throw exception;
        }
    }

    /** Blocks until Remix's done semaphore reaches the value. */
    void waitDxvkDone(long value) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSemaphoreWaitInfo info = VkSemaphoreWaitInfo.calloc(stack).sType$Default()
                    .semaphoreCount(1)
                    .pSemaphores(stack.longs(dxvkDone))
                    .pValues(stack.longs(value));
            int result = vkWaitSemaphores(device, info, WAIT_TIMEOUT_NANOS);
            if (result == VK_TIMEOUT) {
                throw new IllegalStateException("Timed out waiting for Remix to signal value " + value);
            }
            check(result, "vkWaitSemaphores");
        }
    }

    /** Signals the client-done semaphore to the value from the CPU. */
    void signalClientDone(long value) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            check(vkSignalSemaphore(device, VkSemaphoreSignalInfo.calloc(stack).sType$Default()
                    .semaphore(clientDone).value(value)), "vkSignalSemaphore");
        }
    }

    @Override
    public void close() {
        if (device != null) {
            vkDestroySemaphore(device, dxvkDone, null);
            vkDestroySemaphore(device, clientDone, null);
            vkDestroyDevice(device, null);
            device = null;
        }
        if (instance != null) {
            vkDestroyInstance(instance, null);
            instance = null;
        }
    }

    private void createDevice(ByteBuffer glDeviceUuid) {
        try {
            VK.create();
        } catch (IllegalStateException alreadyCreated) {
            // Another user of LWJGL's Vulkan bindings loaded the library first.
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkInstanceCreateInfo instanceInfo = VkInstanceCreateInfo.calloc(stack).sType$Default()
                    .pApplicationInfo(VkApplicationInfo.calloc(stack).sType$Default()
                            .pApplicationName(stack.UTF8("RTX Remix interop sync"))
                            .apiVersion(VK_API_VERSION_1_2));
            PointerBuffer pointer = stack.mallocPointer(1);
            check(vkCreateInstance(instanceInfo, null, pointer), "vkCreateInstance");
            instance = new VkInstance(pointer.get(0), instanceInfo);

            VkPhysicalDevice physicalDevice = pickPhysicalDevice(stack, glDeviceUuid);
            VkDeviceCreateInfo deviceInfo = VkDeviceCreateInfo.calloc(stack).sType$Default()
                    .pNext(VkPhysicalDeviceTimelineSemaphoreFeatures.calloc(stack).sType$Default()
                            .timelineSemaphore(true))
                    .pQueueCreateInfos(VkDeviceQueueCreateInfo.calloc(1, stack).sType$Default()
                            .queueFamilyIndex(0)
                            .pQueuePriorities(stack.floats(1.0f)))
                    .ppEnabledExtensionNames(stack.pointers(
                            stack.UTF8(VK_KHR_EXTERNAL_SEMAPHORE_WIN32_EXTENSION_NAME)));
            check(vkCreateDevice(physicalDevice, deviceInfo, null, pointer), "vkCreateDevice");
            device = new VkDevice(pointer.get(0), physicalDevice, deviceInfo, VK_API_VERSION_1_2);
        }
    }

    private VkPhysicalDevice pickPhysicalDevice(MemoryStack stack, ByteBuffer glDeviceUuid) {
        IntBuffer count = stack.mallocInt(1);
        check(vkEnumeratePhysicalDevices(instance, count, null), "vkEnumeratePhysicalDevices");
        PointerBuffer handles = stack.mallocPointer(count.get(0));
        check(vkEnumeratePhysicalDevices(instance, count, handles), "vkEnumeratePhysicalDevices");
        VkPhysicalDevice discrete = null;
        for (int i = 0; i < handles.capacity(); i++) {
            VkPhysicalDevice candidate = new VkPhysicalDevice(handles.get(i), instance);
            VkPhysicalDeviceIDProperties id = VkPhysicalDeviceIDProperties.calloc(stack).sType$Default();
            VkPhysicalDeviceProperties2 properties = VkPhysicalDeviceProperties2.calloc(stack).sType$Default()
                    .pNext(id);
            vkGetPhysicalDeviceProperties2(candidate, properties);
            String name = properties.properties().deviceNameString();
            if (glDeviceUuid != null && id.deviceUUID().equals(glDeviceUuid)) {
                LOGGER.info("Interop sync: Vulkan device {} matches the GL device UUID", name);
                return candidate;
            }
            if (discrete == null
                    && properties.properties().deviceType() == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) {
                discrete = candidate;
            }
        }
        if (discrete == null) {
            throw new IllegalStateException("No Vulkan device matches the GL context's GPU");
        }
        LOGGER.warn("Interop sync: no Vulkan device matches the GL device UUID; using the first discrete GPU");
        return discrete;
    }

    private long importTimeline(long win32Handle, String debugName) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkSemaphoreCreateInfo createInfo = VkSemaphoreCreateInfo.calloc(stack).sType$Default()
                    .pNext(VkSemaphoreTypeCreateInfo.calloc(stack).sType$Default()
                            .semaphoreType(VK_SEMAPHORE_TYPE_TIMELINE));
            LongBuffer semaphore = stack.mallocLong(1);
            check(vkCreateSemaphore(device, createInfo, null, semaphore), "vkCreateSemaphore " + debugName);
            // Importing an NT handle leaves it owned by Remix.
            int result = vkImportSemaphoreWin32HandleKHR(device,
                    VkImportSemaphoreWin32HandleInfoKHR.calloc(stack).sType$Default()
                            .semaphore(semaphore.get(0))
                            .handleType(VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_OPAQUE_WIN32_BIT)
                            .handle(win32Handle));
            if (result != VK_SUCCESS) {
                vkDestroySemaphore(device, semaphore.get(0), null);
                check(result, "vkImportSemaphoreWin32HandleKHR " + debugName);
            }
            return semaphore.get(0);
        }
    }

    private static void check(int result, String operation) {
        if (result != VK_SUCCESS) {
            throw new IllegalStateException(operation + " failed: VkResult " + result);
        }
    }
}
