/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.gl;

import org.lwjgl.PointerBuffer;
import org.lwjgl.system.JNI;
import org.lwjgl.system.Library;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.SharedLibrary;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;

import static org.lwjgl.system.MemoryUtil.NULL;
import static org.lwjgl.system.MemoryUtil.memAddress;
import static org.lwjgl.system.MemoryUtil.memByteBuffer;
import static org.lwjgl.system.MemoryUtil.memGetInt;
import static org.lwjgl.system.MemoryUtil.memPutAddress;
import static org.lwjgl.system.MemoryUtil.memPutInt;
import static org.lwjgl.system.MemoryUtil.memPutLong;
import static org.lwjgl.system.MemoryUtil.memUTF8;

/**
 * Waits on and signals Remix's interop timeline semaphores from the CPU, through a private
 * Vulkan device on the GL context's GPU, for GL drivers without
 * {@code GL_NV_timeline_semaphore} (AMD, Intel). Their GL cannot import a Vulkan timeline
 * semaphore, so the render thread blocks until Remix has rendered, and the caller finishes
 * its GL work before signalling Remix.
 *
 * <p>Minecraft ships no LWJGL Vulkan bindings before 26.2, so this calls {@code vulkan-1.dll}
 * through LWJGL's core. Struct sizes and offsets are the 64-bit layouts of the Vulkan
 * specification; the mod's native runtime is 64-bit only.
 */
final class VulkanTimelineSync implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(VulkanTimelineSync.class);
    /** A Remix frame never takes this long; a longer wait means the signal will not come. */
    private static final long WAIT_TIMEOUT_NANOS = 5_000_000_000L;

    private static final int VK_SUCCESS = 0;
    private static final int VK_TIMEOUT = 2;
    private static final int VK_API_VERSION_1_2 = 1 << 22 | 2 << 12;
    private static final int VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU = 2;
    private static final int VK_SEMAPHORE_TYPE_TIMELINE = 1;
    private static final int VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_OPAQUE_WIN32_BIT = 2;
    private static final int VK_UUID_SIZE = 16;

    private static final int STYPE_APPLICATION_INFO = 0;
    private static final int STYPE_INSTANCE_CREATE_INFO = 1;
    private static final int STYPE_DEVICE_QUEUE_CREATE_INFO = 2;
    private static final int STYPE_DEVICE_CREATE_INFO = 3;
    private static final int STYPE_SEMAPHORE_CREATE_INFO = 9;
    private static final int STYPE_PHYSICAL_DEVICE_PROPERTIES_2 = 1000059001;
    private static final int STYPE_PHYSICAL_DEVICE_ID_PROPERTIES = 1000071004;
    private static final int STYPE_IMPORT_SEMAPHORE_WIN32_HANDLE_INFO_KHR = 1000078000;
    private static final int STYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES = 1000207000;
    private static final int STYPE_SEMAPHORE_TYPE_CREATE_INFO = 1000207002;
    private static final int STYPE_SEMAPHORE_WAIT_INFO = 1000207004;
    private static final int STYPE_SEMAPHORE_SIGNAL_INFO = 1000207005;

    private SharedLibrary vulkan;
    private long getInstanceProcAddr;
    private long instance;
    private long device;
    private long waitSemaphores;
    private long signalSemaphore;
    private long createSemaphore;
    private long destroySemaphore;
    private long importSemaphore;
    private long destroyDevice;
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
            long info = struct(stack, 40, STYPE_SEMAPHORE_WAIT_INFO, NULL);
            memPutInt(info + 20, 1); // semaphoreCount
            memPutAddress(info + 24, memAddress(stack.longs(dxvkDone))); // pSemaphores
            memPutAddress(info + 32, memAddress(stack.longs(value))); // pValues
            int result = JNI.callPPJI(device, info, WAIT_TIMEOUT_NANOS, waitSemaphores);
            if (result == VK_TIMEOUT) {
                throw new IllegalStateException("Timed out waiting for Remix to signal value " + value);
            }
            check(result, "vkWaitSemaphores");
        }
    }

    /** Signals the client-done semaphore to the value from the CPU. */
    void signalClientDone(long value) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long info = struct(stack, 32, STYPE_SEMAPHORE_SIGNAL_INFO, NULL);
            memPutLong(info + 16, clientDone); // semaphore
            memPutLong(info + 24, value); // value
            check(JNI.callPPI(device, info, signalSemaphore), "vkSignalSemaphore");
        }
    }

    @Override
    public void close() {
        if (device != NULL && destroyDevice != NULL) {
            if (destroySemaphore != NULL) {
                JNI.callPJPV(device, dxvkDone, NULL, destroySemaphore);
                JNI.callPJPV(device, clientDone, NULL, destroySemaphore);
            }
            JNI.callPPV(device, NULL, destroyDevice);
        }
        device = NULL;
        if (instance != NULL) {
            JNI.callPPV(instance, NULL, instanceFunction("vkDestroyInstance"));
            instance = NULL;
        }
        if (vulkan != null) {
            vulkan.free();
            vulkan = null;
        }
    }

    private void createDevice(ByteBuffer glDeviceUuid) {
        try {
            vulkan = Library.loadNative(VulkanTimelineSync.class, "org.lwjgl.vulkan", "vulkan-1");
        } catch (UnsatisfiedLinkError error) {
            throw new IllegalStateException("The Vulkan loader vulkan-1.dll is not available", error);
        }
        getInstanceProcAddr = found(vulkan.getFunctionAddress("vkGetInstanceProcAddr"), "vkGetInstanceProcAddr");
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long application = struct(stack, 48, STYPE_APPLICATION_INFO, NULL);
            memPutAddress(application + 16, memAddress(stack.UTF8("RTX Remix interop sync"))); // pApplicationName
            memPutInt(application + 44, VK_API_VERSION_1_2); // apiVersion
            long instanceInfo = struct(stack, 64, STYPE_INSTANCE_CREATE_INFO, NULL);
            memPutAddress(instanceInfo + 24, application); // pApplicationInfo
            PointerBuffer pointer = stack.callocPointer(1);
            check(JNI.callPPPI(instanceInfo, NULL, memAddress(pointer),
                    instanceFunction("vkCreateInstance")), "vkCreateInstance");
            instance = pointer.get(0);

            long physicalDevice = pickPhysicalDevice(stack, glDeviceUuid);
            long timelineFeatures = struct(stack, 24, STYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES, NULL);
            memPutInt(timelineFeatures + 16, 1); // timelineSemaphore
            long queueInfo = struct(stack, 40, STYPE_DEVICE_QUEUE_CREATE_INFO, NULL);
            memPutInt(queueInfo + 24, 1); // queueCount, of family 0
            memPutAddress(queueInfo + 32, memAddress(stack.floats(1.0f))); // pQueuePriorities
            long deviceInfo = struct(stack, 72, STYPE_DEVICE_CREATE_INFO, timelineFeatures);
            memPutInt(deviceInfo + 20, 1); // queueCreateInfoCount
            memPutAddress(deviceInfo + 24, queueInfo); // pQueueCreateInfos
            memPutInt(deviceInfo + 48, 1); // enabledExtensionCount
            memPutAddress(deviceInfo + 56, memAddress(stack.pointers(
                    stack.UTF8("VK_KHR_external_semaphore_win32")))); // ppEnabledExtensionNames
            pointer.put(0, NULL);
            check(JNI.callPPPPI(physicalDevice, deviceInfo, NULL, memAddress(pointer),
                    instanceFunction("vkCreateDevice")), "vkCreateDevice");
            device = pointer.get(0);
        }
        long getDeviceProcAddr = instanceFunction("vkGetDeviceProcAddr");
        // The two destroy functions first, so close() can clean up if a later one is missing.
        destroyDevice = deviceFunction(getDeviceProcAddr, "vkDestroyDevice");
        destroySemaphore = deviceFunction(getDeviceProcAddr, "vkDestroySemaphore");
        createSemaphore = deviceFunction(getDeviceProcAddr, "vkCreateSemaphore");
        importSemaphore = deviceFunction(getDeviceProcAddr, "vkImportSemaphoreWin32HandleKHR");
        waitSemaphores = deviceFunction(getDeviceProcAddr, "vkWaitSemaphores");
        signalSemaphore = deviceFunction(getDeviceProcAddr, "vkSignalSemaphore");
    }

    private long pickPhysicalDevice(MemoryStack stack, ByteBuffer glDeviceUuid) {
        long enumerate = instanceFunction("vkEnumeratePhysicalDevices");
        long getProperties = instanceFunction("vkGetPhysicalDeviceProperties2");
        IntBuffer count = stack.callocInt(1);
        check(JNI.callPPPI(instance, memAddress(count), NULL, enumerate), "vkEnumeratePhysicalDevices");
        PointerBuffer handles = stack.callocPointer(Math.max(1, count.get(0)));
        check(JNI.callPPPI(instance, memAddress(count), memAddress(handles), enumerate),
                "vkEnumeratePhysicalDevices");
        long discrete = NULL;
        for (int i = 0; i < count.get(0); i++) {
            long candidate = handles.get(i);
            long id = struct(stack, 64, STYPE_PHYSICAL_DEVICE_ID_PROPERTIES, NULL);
            long properties = struct(stack, 840, STYPE_PHYSICAL_DEVICE_PROPERTIES_2, id);
            JNI.callPPV(candidate, properties, getProperties);
            String name = memUTF8(properties + 16 + 20); // properties.deviceName
            if (glDeviceUuid != null && memByteBuffer(id + 16, VK_UUID_SIZE).equals(glDeviceUuid)) {
                LOGGER.info("Interop sync: Vulkan device {} matches the GL device UUID", name);
                return candidate;
            }
            if (discrete == NULL
                    && memGetInt(properties + 16 + 16) == VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU) {
                discrete = candidate;
            }
        }
        if (discrete == NULL) {
            throw new IllegalStateException("No Vulkan device matches the GL context's GPU");
        }
        LOGGER.warn("Interop sync: no Vulkan device matches the GL device UUID; using the first discrete GPU");
        return discrete;
    }

    private long importTimeline(long win32Handle, String debugName) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long typeInfo = struct(stack, 32, STYPE_SEMAPHORE_TYPE_CREATE_INFO, NULL);
            memPutInt(typeInfo + 16, VK_SEMAPHORE_TYPE_TIMELINE); // semaphoreType
            long createInfo = struct(stack, 24, STYPE_SEMAPHORE_CREATE_INFO, typeInfo);
            LongBuffer semaphore = stack.callocLong(1);
            check(JNI.callPPPPI(device, createInfo, NULL, memAddress(semaphore), createSemaphore),
                    "vkCreateSemaphore " + debugName);
            // Importing an NT handle leaves it owned by Remix.
            long importInfo = struct(stack, 48, STYPE_IMPORT_SEMAPHORE_WIN32_HANDLE_INFO_KHR, NULL);
            memPutLong(importInfo + 16, semaphore.get(0)); // semaphore
            memPutInt(importInfo + 28, VK_EXTERNAL_SEMAPHORE_HANDLE_TYPE_OPAQUE_WIN32_BIT); // handleType
            memPutAddress(importInfo + 32, win32Handle); // handle
            int result = JNI.callPPI(device, importInfo, importSemaphore);
            if (result != VK_SUCCESS) {
                JNI.callPJPV(device, semaphore.get(0), NULL, destroySemaphore);
                check(result, "vkImportSemaphoreWin32HandleKHR " + debugName);
            }
            return semaphore.get(0);
        }
    }

    /** A zeroed struct starting with the {@code sType} and {@code pNext} every extensible one has. */
    private static long struct(MemoryStack stack, int size, int sType, long next) {
        long address = stack.ncalloc(8, 1, size);
        memPutInt(address, sType);
        memPutAddress(address + 8, next);
        return address;
    }

    private long instanceFunction(String name) {
        return procAddress(getInstanceProcAddr, instance, name);
    }

    private long deviceFunction(long getDeviceProcAddr, String name) {
        return procAddress(getDeviceProcAddr, device, name);
    }

    private static long procAddress(long getProcAddr, long owner, String name) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            return found(JNI.callPPP(owner, memAddress(stack.ASCII(name)), getProcAddr), name);
        }
    }

    /** Calling a null function pointer would take the whole game down. */
    private static long found(long address, String name) {
        if (address == NULL) {
            throw new IllegalStateException("The Vulkan driver has no " + name);
        }
        return address;
    }

    private static void check(int result, String operation) {
        if (result != VK_SUCCESS) {
            throw new IllegalStateException(operation + " failed: VkResult " + result);
        }
    }
}
