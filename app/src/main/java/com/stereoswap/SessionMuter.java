package com.stereoswap;

import android.media.audiofx.DynamicsProcessing;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;

/**
 * Silences the ORIGINAL (un-swapped) audio of other apps by putting a
 * -90 dB gain effect on their audio session. The captured copy that we
 * swap and replay is taken before this effect, so only the original is muted.
 */
class SessionMuter {
    private static final String TAG = "StereoSwap";
    private final Map<Integer, DynamicsProcessing> effects = new HashMap<>();

    synchronized boolean isMuted(int session) {
        return effects.containsKey(session);
    }

    synchronized void mute(int session) {
        if (session <= 0 || effects.containsKey(session)) return;
        try {
            DynamicsProcessing dp = new DynamicsProcessing(Integer.MAX_VALUE, session, null);
            dp.setInputGainAllChannelsTo(-90f);
            dp.setEnabled(true);
            effects.put(session, dp);
            Log.i(TAG, "Muted original audio of session " + session);
        } catch (Throwable t) {
            Log.w(TAG, "Could not mute session " + session + ": " + t);
        }
    }

    synchronized void unmute(int session) {
        DynamicsProcessing dp = effects.remove(session);
        if (dp != null) {
            try { dp.setEnabled(false); dp.release(); } catch (Throwable ignored) { }
        }
    }

    /** Drop effects whose session has ended. */
    synchronized void retainOnly(java.util.Set<Integer> alive) {
        for (Integer s : new java.util.ArrayList<>(effects.keySet())) {
            if (!alive.contains(s)) unmute(s);
        }
    }

    synchronized void releaseAll() {
        for (DynamicsProcessing dp : effects.values()) {
            try { dp.setEnabled(false); dp.release(); } catch (Throwable ignored) { }
        }
        effects.clear();
    }
}
