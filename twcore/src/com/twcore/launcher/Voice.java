package com.twcore.launcher;

import android.content.Intent;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;

import java.util.ArrayList;
import java.util.Locale;

/** Comandos de voz con el reconocedor del sistema (servicio de Google). */
final class Voice implements RecognitionListener {
    private final MainActivity a;
    private SpeechRecognizer sr;
    private boolean busy;

    Voice(MainActivity a) { this.a = a; }

    void listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(a)) { fallback(); return; }
        if (busy && sr != null) {
            sr.cancel();
            busy = false;
            a.setListening(false);
            a.say("voz cancelada");
            return;
        }
        try {
            if (sr == null) {
                sr = SpeechRecognizer.createSpeechRecognizer(a);
                sr.setRecognitionListener(this);
            }
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, lang());
            i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
            i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
            busy = true;
            a.setListening(true);
            a.say("escuchando... di: \"abre mapas\", \"navega a ...\", \"siguiente\"");
            sr.startListening(i);
        } catch (Exception e) {
            busy = false;
            a.setListening(false);
            fallback();
        }
    }

    private static String lang() {
        Locale l = Locale.getDefault();
        if ("es".equals(l.getLanguage())) {
            String c = l.getCountry();
            return c == null || c.length() == 0 ? "es-ES" : "es-" + c;
        }
        return "es-ES";
    }

    private void fallback() {
        Intent[] tries = {
                new Intent(Intent.ACTION_VOICE_COMMAND),
                new Intent(RecognizerIntent.ACTION_WEB_SEARCH),
        };
        for (Intent t : tries) if (a.startSafe(t)) { a.say("asistente de voz del sistema"); return; }
        a.say("sin reconocimiento de voz: instala/actualiza la app Google");
    }

    void destroy() {
        if (sr != null) {
            try { sr.destroy(); } catch (Exception ignored) {}
            sr = null;
        }
        busy = false;
    }

    @Override public void onResults(Bundle b) {
        busy = false;
        a.setListening(false);
        ArrayList<String> r = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (r == null || r.isEmpty()) { a.say("no te entendí"); return; }
        a.command(r.get(0));
    }

    @Override public void onError(int e) {
        busy = false;
        a.setListening(false);
        String m;
        switch (e) {
            case SpeechRecognizer.ERROR_NO_MATCH: m = "no te entendí, intenta de nuevo"; break;
            case SpeechRecognizer.ERROR_SPEECH_TIMEOUT: m = "no escuché nada"; break;
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: m = "voz: sin internet"; break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: m = "sin permiso de micrófono"; break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: m = "reconocedor ocupado, toca otra vez"; break;
            default: m = "error de voz (" + e + ")";
        }
        a.say(m);
    }

    @Override public void onReadyForSpeech(Bundle params) {}
    @Override public void onBeginningOfSpeech() {}
    @Override public void onRmsChanged(float rmsdB) {}
    @Override public void onBufferReceived(byte[] buffer) {}
    @Override public void onEndOfSpeech() { a.say("procesando..."); }
    @Override public void onPartialResults(Bundle partialResults) {}
    @Override public void onEvent(int eventType, Bundle params) {}
}
