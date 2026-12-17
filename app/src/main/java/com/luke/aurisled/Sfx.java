package com.luke.aurisled;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;

/** MediaPlayer for the app's own sound effects, on the same audio route as the TIE mixer (game sounds),
 *  so the car plays them the same way. Returns a prepared player, or null. */
final class Sfx {
    private Sfx() {
    }

    static MediaPlayer player(Context c, int rawId) {
        MediaPlayer mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            AssetFileDescriptor afd = c.getResources().openRawResourceFd(rawId);
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            afd.close();
            mp.prepare();
            return mp;
        } catch (Exception e) {
            mp.release();
            return null;
        }
    }
}
