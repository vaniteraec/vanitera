package ec.mao.maozapk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/** Voz de navegación en español. Baja el volumen de la música mientras habla. */
final class Speaker {
    private TextToSpeech tts;
    private boolean ready, spanish;
    boolean muted;
    private final AudioManager am;
    private final AudioFocusRequest focus;
    private String pending;

    Speaker(Context c) {
        am = c.getSystemService(AudioManager.class);
        AudioAttributes aa = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(aa).build();
        tts = new TextToSpeech(c.getApplicationContext(), status -> {
            if (status != TextToSpeech.SUCCESS) return;
            ready = true;
            for (Locale l : new Locale[]{new Locale("es", "EC"), new Locale("es", "US"), new Locale("es", "MX"), new Locale("es", "ES"), new Locale("es")}) {
                int r = tts.setLanguage(l);
                if (r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED) { spanish = true; break; }
            }
            tts.setAudioAttributes(aa);
            tts.setSpeechRate(1.0f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override public void onStart(String id) {}
                @Override public void onDone(String id) { am.abandonAudioFocusRequest(focus); }
                @Override public void onError(String id) { am.abandonAudioFocusRequest(focus); }
            });
            if (pending != null) { say(pending); pending = null; }
        });
    }

    boolean hasSpanish() { return !ready || spanish; }

    void say(String text) {
        if (muted || text == null || text.trim().isEmpty()) return;
        if (!ready) { pending = text; return; }
        am.requestAudioFocus(focus);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav" + System.currentTimeMillis());
    }

    void stop() { if (tts != null) tts.stop(); }

    void shutdown() { if (tts != null) tts.shutdown(); }
}
