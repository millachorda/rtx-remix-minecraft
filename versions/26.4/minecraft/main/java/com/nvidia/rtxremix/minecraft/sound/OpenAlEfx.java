/*
 * SPDX-FileCopyrightText: Copyright (c) 2026 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
 * SPDX-License-Identifier: Apache-2.0
 */
package com.nvidia.rtxremix.minecraft.sound;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.AL11;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.EXTEfx;

/** {@link Efx} on the device Minecraft opened. */
final class OpenAlEfx implements Efx {
    @Override
    public boolean supported() {
        long context = ALC10.alcGetCurrentContext();
        long device = context == 0L ? 0L : ALC10.alcGetContextsDevice(context);
        return device != 0L
                && ALC10.alcIsExtensionPresent(device, "ALC_EXT_EFX")
                && ALC10.alcGetInteger(device, EXTEfx.ALC_MAX_AUXILIARY_SENDS) > 0;
    }

    @Override
    public int createSlot() {
        return EXTEfx.alGenAuxiliaryEffectSlots();
    }

    @Override
    public int createReverb() {
        int effect = EXTEfx.alGenEffects();
        EXTEfx.alEffecti(effect, EXTEfx.AL_EFFECT_TYPE, EXTEfx.AL_EFFECT_REVERB);
        return effect;
    }

    @Override
    public int createFilter() {
        int filter = EXTEfx.alGenFilters();
        EXTEfx.alFilteri(filter, EXTEfx.AL_FILTER_TYPE, EXTEfx.AL_FILTER_LOWPASS);
        return filter;
    }

    @Override
    public void deleteSlot(int slot) {
        EXTEfx.alDeleteAuxiliaryEffectSlots(slot);
    }

    @Override
    public void deleteReverb(int reverb) {
        EXTEfx.alDeleteEffects(reverb);
    }

    @Override
    public void deleteFilter(int filter) {
        EXTEfx.alDeleteFilters(filter);
    }

    @Override
    public void applyReverb(int slot, int reverb, ReverbParams params, double echo) {
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_GAINHF, (float) params.gainHf());
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_TIME, (float) params.decay());
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_DECAY_HFRATIO, (float) params.decayHfRatio());
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_REFLECTIONS_DELAY, (float) params.reflectionsDelay());
        EXTEfx.alEffectf(reverb, EXTEfx.AL_REVERB_LATE_REVERB_DELAY, (float) params.lateDelay());
        EXTEfx.alAuxiliaryEffectSloti(slot, EXTEfx.AL_EFFECTSLOT_EFFECT, reverb);
        EXTEfx.alAuxiliaryEffectSlotf(slot, EXTEfx.AL_EFFECTSLOT_GAIN, (float) (params.level() * echo));
    }

    @Override
    public void applySource(int source, int slot, int filter, SourceParams params) {
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, (float) params.gain());
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, (float) params.gainHf());
        AL10.alSourcei(source, EXTEfx.AL_DIRECT_FILTER, filter);
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAIN, (float) params.send());
        EXTEfx.alFilterf(filter, EXTEfx.AL_LOWPASS_GAINHF, (float) params.sendHf());
        AL11.alSource3i(source, EXTEfx.AL_AUXILIARY_SEND_FILTER, slot, 0, filter);
        // Without this the reverb of a sound would stay at full level out to the end of its range.
        AL10.alSourcef(source, EXTEfx.AL_ROOM_ROLLOFF_FACTOR, 1.0f);
    }

    @Override
    public int error() {
        return AL10.alGetError();
    }
}
