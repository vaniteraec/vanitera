package ec.mao.maozapk;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Voz de navegación en español. En estos radios la música por Bluetooth sale por otro canal y tapa
 * la voz, así que antes de hablar la pausa y al terminar la vuelve a poner.
 */
final class Speaker {
    interface Music { boolean pauseIfPlaying(); void resume(); }
    Music music;
    private boolean pausedByUs;
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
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
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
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
                @Override public void onDone(String id) { finished(); }
                @Override public void onError(String id) { finished(); }
            });
            if (pending != null) { say(pending); pending = null; }
        });
    }

    boolean hasSpanish() { return !ready || spanish; }

    void say(String text) {
        if (muted || text == null || text.trim().isEmpty()) return;
        if (!ready) { pending = text; return; }
        h.removeCallbacks(resumeMusic);
        am.requestAudioFocus(focus);
        boolean paused = false;
        if (!pausedByUs && music != null) {
            try { paused = music.pauseIfPlaying(); } catch (Exception ignored) {}
            if (paused) pausedByUs = true;
        }
        // Si se pausó la música Bluetooth, se espera un instante a que el radio cambie de canal.
        h.postDelayed(() -> tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav" + System.currentTimeMillis()), paused ? 600 : 0);
    }

    private final Runnable resumeMusic = () -> {
        if (tts != null && tts.isSpeaking()) return;
        if (pausedByUs && music != null) {
            pausedByUs = false;
            try { music.resume(); } catch (Exception ignored) {}
        }
    };

    private void finished() {
        am.abandonAudioFocusRequest(focus);
        h.postDelayed(resumeMusic, 700);
    }

    void stop() { if (tts != null) tts.stop(); }

    void shutdown() { if (tts != null) tts.shutdown(); }
}
