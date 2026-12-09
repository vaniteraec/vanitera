package com.stradaos.launcher;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

/**
 * MAOZ: Jarvis, el asistente de voz. Sin IA, sin cuentas y sin pagos: entiende una lista de órdenes (VoiceCommands),
 * responde con la voz del sistema (grave y pausada) y se despierta con «Hola Jarvis» (WakeWord, sin internet).
 * La pantalla de Jarvis es una capa encima del inicio con un orbe animado; al cerrarla se libera todo.
 */
final class Jarvis {
    private Jarvis() { }

    static final int REQ_MIC = 4207, REQ_VOICE = 4208;
    static final String P_ENGINE = "voice_engine";
    /** 3.3: la voz de Google falló hace poco (sin internet, sin permiso…): se usa la voz sin internet un rato. */
    private static long googleFailedAt;
    private static TextView fix;

    /** 3.3: dictado para el buscador (el micrófono de «¿A dónde vamos?»): lo dicho va al campo, no a las órdenes. */
    interface Dictate { void on(String text); }
    private static Dictate dictateCb;

    static void dictate(Main a, Dictate cb) {
        boolean was = isOpen();
        dictateCb = cb;
        open(a, false);
        if (was || isOpen()) {
            setStatus("Di el lugar");
            if (said != null) said.setText("Por ejemplo: «Clínica Kennedy» o «Mall del Sol»");
        }
    }
    static final String P_WAKE = "jarvis_wake", P_VOICE = "jarvis_voice", P_DEEP = "jarvis_deep", P_SENS = "jarvis_sens";
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private static Main host;
    private static boolean resumed;
    private static FrameLayout overlay;
    private static Orb orb;
    private static TextView status, said, help;
    private static SpeechRecognizer rec;
    private static boolean closeAfterSpeech, listenAfterSpeech;
    private static int misses;

    static String name(Context c) {
        String n = c.getSharedPreferences("launcher", 0).getString("user_name", "").trim();
        return n.length() > 0 ? n : "Mao";
    }

    // ───────────────────────── ciclo de vida (lo llama Main) ─────────────────────────

    static void resume(Main a) {
        host = a;
        resumed = true;
        PhoneDrop.attach(a);
        armWake();
    }

    static void pause(Main a) {
        resumed = false;
        WakeWord.stop();
    }

    private static void armWake() {
        Main a = host;
        if (a == null || !resumed || isOpen()) return;
        SharedPreferences p = a.getSharedPreferences("launcher", 0);
        if (!p.getBoolean(P_WAKE, false) || !WakeWord.enrolled(a) || !hasMic(a)) return;
        WakeWord.start(a, new WakeWord.Listener() { public void onWake() {
            Main m = host;
            if (m != null && resumed) open(m, true);
        } });
    }

    private static boolean hasMic(Context a) {
        return Build.VERSION.SDK_INT < 23 || a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    static boolean isOpen() { return overlay != null && overlay.getParent() != null; }

    // ───────────────────────── pantalla de Jarvis ─────────────────────────

    static void open(final Main a, boolean greet) {
        host = a;
        if (!hasMic(a)) {
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        WakeWord.stop();
        if (isOpen()) { listen(a); return; }
        final float s = a.getResources().getDisplayMetrics().density;
        ViewGroup root = (ViewGroup) a.findViewById(android.R.id.content);
        overlay = new FrameLayout(a);
        overlay.setBackgroundColor(Main.LIGHT ? 0xE6F1ECFB : 0xE60B0716);
        overlay.setClickable(true);
        overlay.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { close(); } });

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setClickable(true);   // tocar el contenido no cierra

        orb = new Orb(a);
        orb.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(a); } });
        col.addView(orb, new LinearLayout.LayoutParams((int) (210 * s), (int) (210 * s)));

        TextView title = text(a, "JARVIS", 13, Main.LIGHT ? 0xFF6A4FC4 : 0xFFB9A4FF, true);
        title.setPadding(0, (int) (4 * s), 0, 0);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.3f);
        col.addView(title);
        status = text(a, "", 26, Main.TEXT, true);
        status.setGravity(Gravity.CENTER);
        status.setPadding((int) (24 * s), (int) (8 * s), (int) (24 * s), 0);
        col.addView(status);
        said = text(a, "", 17, Main.SOFT, false);
        said.setGravity(Gravity.CENTER);
        said.setPadding((int) (24 * s), (int) (6 * s), (int) (24 * s), 0);
        col.addView(said);
        help = text(a, VoiceCommands.HELP, 15, Main.MUTED, false);
        help.setPadding((int) (24 * s), (int) (12 * s), (int) (24 * s), 0);
        help.setVisibility(View.GONE);
        help.setGravity(Gravity.CENTER);
        col.addView(help);

        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER);
        row.setPadding(0, (int) (18 * s), 0, 0);
        row.addView(pill(a, s, "Hablar", true, new Runnable() { public void run() { listen(a); } }));
        row.addView(pill(a, s, "Recibir ubicación", false, new Runnable() { public void run() { close(); PhoneDrop.open(a); } }));
        row.addView(pill(a, s, "Qué puedo decir", false, new Runnable() { public void run() {
            help.setVisibility(help.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        } }));
        row.addView(pill(a, s, "Guía", false, new Runnable() { public void run() { close(); Guia.open(a, -1); } }));
        row.addView(pill(a, s, "Ajustes", false, new Runnable() { public void run() { close(); settings(a); } }));
        row.addView(pill(a, s, "Cerrar", false, new Runnable() { public void run() { close(); } }));
        col.addView(row);
        // 3.3: botón para arreglar lo que falte (descargar la voz sin internet, dar permiso…); oculto si todo está bien
        fix = pill(a, s, "", true, null);
        fix.setVisibility(View.GONE);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, -2);
        fl.gravity = Gravity.CENTER_HORIZONTAL;
        fl.topMargin = (int) (14 * s);
        col.addView(fix, fl);

        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        overlay.addView(col, cl);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(220).start();
        orb.setScaleX(0.6f); orb.setScaleY(0.6f);
        orb.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(new android.view.animation.OvershootInterpolator(1.6f)).start();
        duck(a, true);
        misses = 0;
        if (greet) {
            setStatus("Hola, " + name(a));
            speak(a, "Hola " + name(a) + ", ¿en qué te puedo ayudar?", false, true);
        } else listen(a);
    }

    static void close() {
        stopRec();
        VozLocal.stop();
        fix = null;
        dictateCb = null;
        if (tts != null) tts.stop();
        final FrameLayout o = overlay;
        overlay = null;
        if (o != null && o.getParent() != null) {
            o.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() { public void run() {
                if (o.getParent() != null) ((ViewGroup) o.getParent()).removeView(o);
            } }).start();
        }
        orb = null; status = null; said = null; help = null;
        Main a = host;
        if (a != null) duck(a, false);
        scheduleTtsShutdown();
        ui.postDelayed(new Runnable() { public void run() { armWake(); } }, 600);
    }

    static void setStatus(String t) { if (status != null) status.setText(t); }

    /** Para quien no tiene la pantalla de Jarvis abierta (p. ej., llegó una ubicación del celular): solo habla. */
    static void say(Main a, String t) {
        if (isOpen()) { setStatus(t); speak(a, t, true, false); }
        else speak(a, t, false, false);
    }

    /** Lo llama VoiceCommands cuando la orden ya se hizo: Jarvis responde y se cierra al terminar de hablar. */
    static void done(Main a, String reply) {
        setStatus(reply);
        speak(a, reply, true, false);
    }

    // ───────────────────────── escuchar ─────────────────────────

    private static void stopRec() {
        if (rec != null) { try { rec.destroy(); } catch (Throwable ignored) { } rec = null; }
    }

    /**
     * 3.3: qué motor usar. «auto»: Google si hay internet y no falló hace poco; si no, la voz sin internet (Vosk);
     * si no está descargada, el reconocedor del sistema (otra app) o, en último caso, nada (con un botón para arreglarlo).
     */
    static String engine(Context a) {
        String pref = a.getSharedPreferences("launcher", 0).getString(P_ENGINE, "auto");
        boolean g = googleOk(a), v = VozLocal.ready(a) && VozLocal.libOk();
        if ("vosk".equals(pref)) return v ? "vosk" : g ? "google" : intentOk(a) ? "intent" : "none";
        if ("google".equals(pref)) return g ? "google" : v ? "vosk" : intentOk(a) ? "intent" : "none";
        boolean recentFail = googleFailedAt > 0 && SystemClock.elapsedRealtime() - googleFailedAt < 10 * 60_000L;
        if (g && online(a) && !recentFail) return "google";
        if (v) return "vosk";
        if (g) return "google";
        return intentOk(a) ? "intent" : "none";
    }

    static boolean googleOk(Context a) {
        try { return SpeechRecognizer.isRecognitionAvailable(a); } catch (Throwable e) { return false; }
    }

    static boolean intentOk(Context a) {
        try {
            return !a.getPackageManager().queryIntentActivities(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), 0).isEmpty();
        } catch (Throwable e) { return false; }
    }

    @SuppressWarnings("deprecation")
    static boolean online(Context a) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Throwable e) { return true; }
    }

    /** Muestra (o esconde, con null) el botón para arreglar el problema de voz. */
    private static void showFix(String label, final Runnable r) {
        if (fix == null) return;
        if (label == null) { fix.setVisibility(View.GONE); return; }
        fix.setText(label);
        fix.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { r.run(); } });
        fix.setVisibility(View.VISIBLE);
    }

    private static void offerDownload(final Main a) {
        if (!VozLocal.libOk()) return;
        showFix("Descargar voz sin internet (" + VozLocal.MODEL_SIZE + ")", new Runnable() { public void run() { downloadVoice(a, true); } });
    }

    /** Descarga el modelo de voz con el avance en la pantalla de Jarvis (si está abierta) y un aviso al terminar. */
    static void downloadVoice(final Main a, final boolean thenListen) {
        if (VozLocal.downloading) { a.maozToast("La descarga ya está en curso (" + Math.max(0, VozLocal.downloadPct) + " %)"); return; }
        showFix(null, null);
        setStatus("Descargando la voz sin internet…");
        if (said != null) said.setText("Una sola vez, con Wi-Fi. Puedes seguir usando la pantalla.");
        VozLocal.download(a, new VozLocal.Progress() { public void on(int pct, String msg) {
            if (pct >= 0 && pct < 100) { setStatus(msg); return; }
            if (pct == 100) {
                Aviso.show(a, "mic", Aviso.GREEN, "Voz sin internet lista", "Jarvis ya te entiende sin datos", 6000, null);
                a.getSharedPreferences("launcher", 0).edit().putString(P_ENGINE, "auto").apply();
                if (isOpen()) { setStatus("Listo. Toca el orbe y habla."); if (thenListen) listen(a); }
            } else {
                Aviso.show(a, "warning", Aviso.AMBER, "No se descargó la voz", msg, 7000, null);
                if (isOpen()) { setStatus(msg); offerDownload(a); }
            }
        } });
    }

    static void listen(final Main a) {
        if (!isOpen()) return;
        if (tts != null) tts.stop();
        showFix(null, null);
        String eng = engine(a);
        if ("vosk".equals(eng)) { listenLocal(a); return; }
        if ("intent".equals(eng)) { listenIntent(a); return; }
        if ("none".equals(eng)) {
            setStatus("Esta pantalla no trae reconocimiento de voz");
            if (said != null) said.setText(VozLocal.libOk() ? "Descarga la voz sin internet (" + VozLocal.MODEL_SIZE + ", una vez con Wi-Fi) y Jarvis te entenderá sin datos."
                : "Instala o actualiza la app «Google» desde la tienda.");
            offerDownload(a);
            return;
        }
        stopRec();
        rec = SpeechRecognizer.createSpeechRecognizer(a);
        final boolean[] ready = {false}, over = {false};
        // algunas pantallas se quedan colgadas sin responder: a los 6 s se pasa a la voz sin internet
        final Runnable watchdog = new Runnable() { public void run() {
            if (!ready[0] && !over[0] && isOpen()) { over[0] = true; googleFail(a, SpeechRecognizer.ERROR_CLIENT); }
        } };
        ui.postDelayed(watchdog, 6000);
        rec.setRecognitionListener(new RecognitionListener() {
            public void onReadyForSpeech(Bundle b) { ready[0] = true; setStatus("Te escucho…"); if (said != null) said.setText(""); if (orb != null) orb.mode = Orb.LISTEN; }
            public void onBeginningOfSpeech() { }
            public void onRmsChanged(float v) { if (orb != null) orb.level = Math.max(0, Math.min(1, (v + 2) / 12f)); }
            public void onBufferReceived(byte[] b) { }
            public void onEndOfSpeech() { if (orb != null) orb.mode = Orb.THINK; }
            public void onPartialResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r != null && !r.isEmpty() && said != null) said.setText("«" + r.get(0) + "»");
            }
            public void onEvent(int t, Bundle b) { }
            public void onError(int e) {
                if (over[0]) return;
                over[0] = true;
                ui.removeCallbacks(watchdog);
                if (orb != null) orb.mode = Orb.IDLE;
                if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) { missed(a); return; }
                googleFail(a, e);
            }
            public void onResults(Bundle b) {
                if (over[0]) return;
                over[0] = true;
                ui.removeCallbacks(watchdog);
                handle(a, b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
            }
        });
        Intent i = recognizeIntent(a);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        try { rec.startListening(i); } catch (Throwable e) { over[0] = true; ui.removeCallbacks(watchdog); googleFail(a, SpeechRecognizer.ERROR_CLIENT); }
    }

    private static Intent recognizeIntent(Main a) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-419");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-419");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra("android.speech.extra.PREFER_OFFLINE", true);   // sin datos si el español está descargado
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
        return i;
    }

    /** No se oyó nada: a la segunda vez se cierra. */
    private static void missed(Main a) {
        if (orb != null) orb.mode = Orb.IDLE;
        if (++misses >= 2) { close(); return; }
        setStatus("No te escuché. Toca el orbe para hablar.");
    }

    /** La voz de Google falló: se explica por qué y, si está la voz sin internet, se sigue con ella sin que se note. */
    private static void googleFail(final Main a, int e) {
        stopRec();
        googleFailedAt = SystemClock.elapsedRealtime();
        if (VozLocal.ready(a) && VozLocal.libOk()) { listenLocal(a); return; }
        String why;
        switch (e) {
            case SpeechRecognizer.ERROR_NETWORK: case SpeechRecognizer.ERROR_NETWORK_TIMEOUT: why = "Sin internet para entenderte"; break;
            case SpeechRecognizer.ERROR_AUDIO: why = "No pude usar el micrófono"; break;
            case SpeechRecognizer.ERROR_SERVER: why = "El servicio de voz de Google falló"; break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY: why = "La voz está ocupada por otra app"; break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS: why = "La app «Google» no tiene permiso de micrófono"; break;
            default: why = "La voz de Google no respondió (" + e + ")";
        }
        setStatus(why);
        if (said != null) said.setText(VozLocal.libOk() ? "Solución: descarga la voz sin internet (" + VozLocal.MODEL_SIZE + ", una vez con Wi-Fi)."
            : e == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "Ajustes de Android → Apps → Google → Permisos → Micrófono." : "");
        offerDownload(a);
    }

    /** 3.3: voz sin internet (Vosk). */
    private static void listenLocal(final Main a) {
        stopRec();
        boolean cold = !VozLocal.loaded();
        setStatus(cold ? "Preparando la voz sin internet…" : "Te escucho…");
        if (said != null) said.setText(cold ? "Unos segundos la primera vez" : "");
        if (orb != null) orb.mode = cold ? Orb.THINK : Orb.LISTEN;
        VozLocal.listen(a, new VozLocal.Cb() {
            public void ready() { setStatus("Te escucho…"); if (said != null) said.setText(""); if (orb != null) orb.mode = Orb.LISTEN; }
            public void partial(String t) { if (said != null && t.length() > 0) said.setText("«" + t + "»"); }
            public void level(float v) { if (orb != null) orb.level = Math.min(1f, v * 1.6f); }
            public void result(String t) {
                if (!isOpen()) return;
                if (t.length() == 0) { missed(a); return; }
                ArrayList<String> r = new ArrayList<String>();
                r.add(t);
                handle(a, r);
            }
            public void error(String m) {
                if (!isOpen()) return;
                if (orb != null) orb.mode = Orb.IDLE;
                setStatus(m);
                if (said != null) said.setText("Prueba el micrófono en Ajustes de Jarvis → «Probar el micrófono».");
            }
        });
    }

    /** El reconocedor de otra app (ventana del sistema): la respuesta llega por Main.onActivityResult. */
    private static void listenIntent(Main a) {
        try {
            a.startActivityForResult(recognizeIntent(a), REQ_VOICE);
            setStatus("Habla ahora…");
        } catch (Throwable e) {
            setStatus("No pude abrir el reconocimiento de voz");
            offerDownload(a);
        }
    }

    /** Main.onActivityResult(REQ_VOICE). */
    static void onVoiceResult(Main a, Intent data) {
        if (!isOpen()) return;
        ArrayList<String> r = data == null ? null : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty()) { missed(a); return; }
        handle(a, r);
    }

    /** Frases reconocidas → orden. */
    private static void handle(Main a, ArrayList<String> r) {
        if (r == null || r.isEmpty()) { setStatus("No te escuché."); return; }
        if (said != null) said.setText("«" + r.get(0) + "»");
        if (dictateCb != null) {
            Dictate d = dictateCb;
            String t = r.get(0).trim().replaceFirst("(?iu)^(ll[eé]vame|vamos|ir|quiero ir|navega|busca|b[uú]scame)( a| al| hacia| hasta)? ", "");
            close();
            d.on(t);
            return;
        }
        String out = null;
        for (String t : r) { out = VoiceCommands.run(a, t); if (out != null) break; }
        if (out == null) {
            if (orb != null) orb.mode = Orb.IDLE;
            setStatus("No entendí");
            speak(a, "No te entendí, " + name(a) + ". Puedes decir, por ejemplo: llévame a Mall del Sol.", false, false);
            if (help != null) help.setVisibility(View.VISIBLE);
        }
    }

    private static void duck(Context c, boolean on) {
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (on) am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            else am.abandonAudioFocus(null);
        } catch (Throwable ignored) { }
    }

    // ───────────────────────── voz de Jarvis (texto a voz del sistema, sin internet) ─────────────────────────

    private static TextToSpeech tts;
    private static boolean ttsReady;
    private static String pending;
    private static final Runnable shutdown = new Runnable() { public void run() {
        if (isOpen()) return;
        if (tts != null) { try { tts.shutdown(); } catch (Throwable ignored) { } }
        tts = null; ttsReady = false;
    } };

    private static void scheduleTtsShutdown() {
        ui.removeCallbacks(shutdown);
        ui.postDelayed(shutdown, 45000);   // libera la RAM del motor de voz si no se usa
    }

    private static void initTts(final Context c) {
        ui.removeCallbacks(shutdown);
        if (tts != null) return;
        tts = new TextToSpeech(c.getApplicationContext(), new TextToSpeech.OnInitListener() {
            public void onInit(int st) {
                if (st != TextToSpeech.SUCCESS || tts == null) return;
                pickVoice(c);
                ttsReady = true;
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    public void onStart(String id) { ui.post(new Runnable() { public void run() { if (orb != null) orb.mode = Orb.SPEAK; } }); }
                    public void onDone(String id) { ui.post(new Runnable() { public void run() { afterSpeech(); } }); }
                    @SuppressWarnings("deprecation") public void onError(String id) { ui.post(new Runnable() { public void run() { afterSpeech(); } }); }
                });
                if (pending != null) { String t = pending; pending = null; say0(t); }
            }
        });
    }

    private static void afterSpeech() {
        if (orb != null) orb.mode = Orb.IDLE;
        Main a = host;
        if (closeAfterSpeech) { closeAfterSpeech = false; close(); }
        else if (listenAfterSpeech) { listenAfterSpeech = false; if (a != null) listen(a); }
        if (!isOpen()) scheduleTtsShutdown();
    }

    static void speak(Context c, String t, boolean thenClose, boolean thenListen) {
        closeAfterSpeech = thenClose;
        listenAfterSpeech = thenListen;
        initTts(c);
        if (!ttsReady) {
            pending = t;
            // si el motor de voz no responde, no dejar a la persona esperando
            ui.postDelayed(new Runnable() { public void run() { if (!ttsReady && pending != null) { pending = null; afterSpeech(); } } }, 2500);
            return;
        }
        say0(t);
    }

    @SuppressWarnings("deprecation")
    private static void say0(String t) {
        if (tts == null) return;
        HashMap<String, String> p = new HashMap<String, String>();
        p.put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "j" + SystemClock.uptimeMillis());
        p.put(TextToSpeech.Engine.KEY_PARAM_STREAM, String.valueOf(AudioManager.STREAM_MUSIC));
        tts.speak(t, TextToSpeech.QUEUE_FLUSH, p);
    }

    /** Voces en español instaladas, primero las de Latinoamérica, sin internet y masculinas si se sabe. */
    static List<Voice> voices() {
        List<Voice> out = new ArrayList<Voice>();
        if (tts == null || Build.VERSION.SDK_INT < 21) return out;
        try {
            for (Voice v : tts.getVoices()) {
                if (v.getLocale() == null || !"es".equals(v.getLocale().getLanguage())) continue;
                if (v.isNetworkConnectionRequired()) continue;
                if (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                out.add(v);
            }
        } catch (Throwable ignored) { }
        java.util.Collections.sort(out, new java.util.Comparator<Voice>() {
            public int compare(Voice x, Voice y) { return score(y) - score(x); }
        });
        return out;
    }

    private static int score(Voice v) {
        String n = v.getName().toLowerCase(Locale.ROOT);
        String co = v.getLocale().getCountry();
        int sc = 0;
        if ("US".equals(co) || "MX".equals(co) || "419".equals(co) || "EC".equals(co) || "CO".equals(co)) sc += 4;
        if (n.contains("male") && !n.contains("female")) sc += 3;
        if (n.contains("esd") || n.contains("eed") || n.contains("esc")) sc += 2;   // voces masculinas habituales de Google
        if (n.contains("local")) sc += 1;
        return sc;
    }

    private static void pickVoice(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        try {
            boolean set = false;
            if (Build.VERSION.SDK_INT >= 21) {
                String want = p.getString(P_VOICE, "");
                List<Voice> vs = voices();
                for (Voice v : vs) if (v.getName().equals(want)) { tts.setVoice(v); set = true; break; }
                if (!set && !vs.isEmpty()) { tts.setVoice(vs.get(0)); set = true; }
            }
            if (!set) {
                int r = tts.setLanguage(new Locale("es", "US"));
                if (r < 0) tts.setLanguage(new Locale("es", "ES"));
            }
            tts.setPitch(p.getBoolean(P_DEEP, true) ? 0.78f : 1f);   // grave y pausada, al estilo de un mayordomo
            tts.setSpeechRate(0.98f);
        } catch (Throwable ignored) { }
    }

    // ───────────────────────── ajustes de Jarvis ─────────────────────────

    /** Estado de cada pieza de la voz, en palabras (para Ajustes de Jarvis). */
    static String voiceDiag(Context a) {
        StringBuilder b = new StringBuilder();
        b.append(hasMic(a) ? "✓ Permiso de micrófono" : "✗ Falta el permiso de micrófono");
        b.append(googleOk(a) ? "\n✓ Voz de Google instalada" : "\n✗ Sin voz de Google en esta pantalla");
        b.append(online(a) ? " · con internet" : " · sin internet");
        if (!VozLocal.libOk()) b.append("\n✗ Voz sin internet no disponible");
        else b.append(VozLocal.ready(a) ? "\n✓ Voz sin internet instalada" : "\n• Voz sin internet sin descargar");
        b.append("\nAhora usa: ");
        String e = engine(a);
        b.append("google".equals(e) ? "Google" : "vosk".equals(e) ? "voz sin internet" : "intent".equals(e) ? "el reconocedor del sistema" : "ninguno (descarga la voz sin internet)");
        return b.toString();
    }

    static void settings(final Main a) {
        final SharedPreferences p = a.getSharedPreferences("launcher", 0);
        final float s = a.getResources().getDisplayMetrics().density;
        initTts(a);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * s);
        box.setPadding(pad, (int) (6 * s), pad, pad);

        final Switch wake = new Switch(a);
        final boolean[] lock = {false};
        wake.setChecked(p.getBoolean(P_WAKE, false) && WakeWord.enrolled(a));
        LinearLayout wr = switchRow(a, s, "Escuchar «Hola Jarvis»", "Solo mientras MAOZ está en pantalla. Se apaga solo al abrir otra app o en llamadas.", wake);
        box.addView(wr);
        final AlertDialog[] dlg = new AlertDialog[1];
        wake.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean v) {
                if (lock[0]) return;
                if (v && !WakeWord.enrolled(a)) {
                    lock[0] = true; wake.setChecked(false); lock[0] = false;
                    if (dlg[0] != null) dlg[0].dismiss();
                    enroll(a);
                    return;
                }
                p.edit().putBoolean(P_WAKE, v).apply();
                if (!v) WakeWord.stop();
            }
        });

        box.addView(button(a, s, WakeWord.enrolled(a) ? "Volver a enseñarle mi voz" : "Enseñarle mi voz (3 veces «Hola Jarvis»)", new Runnable() { public void run() {
            if (dlg[0] != null) dlg[0].dismiss();
            enroll(a);
        } }));

        TextView sl = text(a, "Sensibilidad", 16, Main.TEXT, true);
        sl.setPadding(0, (int) (18 * s), 0, (int) (6 * s));
        box.addView(sl);
        LinearLayout sens = new LinearLayout(a);
        final String[] names = {"Baja", "Media", "Alta"};
        final TextView[] sb = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int lv = i + 1;
            sb[i] = text(a, names[i], 16, Main.TEXT, true);
            sb[i].setGravity(Gravity.CENTER);
            sb[i].setPadding(0, (int) (10 * s), 0, (int) (10 * s));
            sb[i].setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                p.edit().putInt(P_SENS, lv).apply();
                recalibrate(a, lv);
                markSeg(sb, lv, s);
            } });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
            l.rightMargin = (int) (6 * s);
            sens.addView(sb[i], l);
        }
        markSeg(sb, p.getInt(P_SENS, 2), s);
        box.addView(sens);
        TextView sh = text(a, "Si se activa solo con la música, baja la sensibilidad. Si no te escucha, súbela.", 13, Main.MUTED, false);
        sh.setPadding(0, (int) (6 * s), 0, 0);
        box.addView(sh);

        final Switch deep = new Switch(a);
        deep.setChecked(p.getBoolean(P_DEEP, true));
        LinearLayout dr = switchRow(a, s, "Voz grave", "Más pausada y profunda", deep);
        dr.setPadding(0, (int) (18 * s), 0, 0);
        box.addView(dr);
        deep.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            public void onCheckedChanged(CompoundButton b, boolean v) {
                p.edit().putBoolean(P_DEEP, v).apply();
                if (tts != null) { pickVoice(a); speak(a, "Hola " + name(a) + ", soy Jarvis.", false, false); }
            }
        });
        box.addView(button(a, s, "Cambiar voz", new Runnable() { public void run() {
            List<Voice> vs = voices();
            if (vs.isEmpty()) { a.maozToast("No hay otras voces en español instaladas. Instala «Servicios de voz de Google»."); return; }
            String cur = p.getString(P_VOICE, "");
            int idx = 0;
            for (int i = 0; i < vs.size(); i++) if (vs.get(i).getName().equals(cur)) idx = (i + 1) % vs.size();
            p.edit().putString(P_VOICE, vs.get(idx).getName()).apply();
            pickVoice(a);
            speak(a, "Hola " + name(a) + ", soy Jarvis. ¿Te gusta esta voz?", false, false);
            a.maozToast("Voz " + (idx + 1) + " de " + vs.size());
        } }));

        // 3.3: reconocimiento de voz (con o sin internet) y prueba del micrófono
        TextView vt = text(a, "Reconocimiento de voz", 16, Main.TEXT, true);
        vt.setPadding(0, (int) (22 * s), 0, (int) (6 * s));
        box.addView(vt);
        LinearLayout eng = new LinearLayout(a);
        final String[] ek = {"auto", "google", "vosk"};
        final String[] en = {"Automático", "Google", "Sin internet"};
        final TextView[] eb = new TextView[3];
        String cur = p.getString(P_ENGINE, "auto");
        for (int i = 0; i < 3; i++) {
            final int k = i;
            eb[i] = text(a, en[i], 15, Main.TEXT, true);
            eb[i].setGravity(Gravity.CENTER);
            eb[i].setPadding(0, (int) (10 * s), 0, (int) (10 * s));
            eb[i].setOnClickListener(new View.OnClickListener() { public void onClick(View v) {
                p.edit().putString(P_ENGINE, ek[k]).apply();
                markSeg(eb, k + 1, s);
                if (k == 2 && !VozLocal.ready(a)) a.maozToast("Primero descarga la voz sin internet (botón de abajo)");
            } });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
            l.rightMargin = (int) (6 * s);
            eng.addView(eb[i], l);
        }
        int ci = java.util.Arrays.asList(ek).indexOf(cur);
        markSeg(eb, (ci < 0 ? 0 : ci) + 1, s);
        box.addView(eng);
        final TextView diag = text(a, voiceDiag(a), 13, Main.MUTED, false);
        diag.setPadding(0, (int) (8 * s), 0, 0);
        box.addView(diag);
        if (VozLocal.libOk()) box.addView(button(a, s, VozLocal.ready(a) ? "Voz sin internet: instalada ✓ (volver a descargar)" : "Descargar voz sin internet (" + VozLocal.MODEL_SIZE + ")", new Runnable() { public void run() {
            if (dlg[0] != null) dlg[0].dismiss();
            downloadVoice(a, false);
            a.maozToast("Descargando la voz sin internet… te aviso al terminar");
        } }));
        box.addView(button(a, s, "Probar el micrófono (4 segundos)", new Runnable() { public void run() {
            if (!hasMic(a)) { a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC); return; }
            diag.setText("Habla ahora… ▁");
            VozLocal.micTest(new VozLocal.MicTest() {
                public void level(float v) {
                    String bars = "▁▂▃▄▅▆▇█";
                    int n = Math.min(16, Math.round(v * 40));
                    StringBuilder b = new StringBuilder("Habla ahora… ");
                    for (int i = 0; i < n; i++) b.append(bars.charAt(Math.min(7, i / 2)));
                    diag.setText(b.toString());
                }
                public void done(float max, String msg) { diag.setText(msg + "\n\n" + voiceDiag(a)); }
            });
        } }));

        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.addView(box);
        dlg[0] = new TB(a, Main.dlg()).setTitle("Ajustes de Jarvis").setView(sv).setPositiveButton("Listo", null).create();
        dlg[0].setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) { scheduleTtsShutdown(); armWake(); }
        });
        dlg[0].show();
    }

    private static void markSeg(TextView[] sb, int lv, float s) {
        for (int i = 0; i < sb.length; i++) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(14 * s);
            boolean on = i + 1 == lv;
            g.setColor(on ? Maoz.PURPLE : (Main.LIGHT ? 0x14000000 : 0x1FFFFFFF));
            sb[i].setBackground(g);
            sb[i].setTextColor(on ? Color.WHITE : Main.TEXT);
        }
    }

    private static void recalibrate(Context c, int sens) {
        float[][][] t = WakeWord.load(c);
        if (t == null) return;
        List<float[][]> l = new ArrayList<float[][]>();
        for (float[][] x : t) l.add(x);
        try { WakeWord.save(c, l, WakeWord.calibrate(l, sens), WakeWord.baseFloor); } catch (Throwable ignored) { }
    }

    /** Aprender la voz: 3 veces «Hola Jarvis», con la música apagada. */
    static void enroll(final Main a) {
        if (!hasMic(a)) { a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC); return; }
        WakeWord.stop();
        final float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (22 * s);
        box.setPadding(pad, (int) (6 * s), pad, pad);
        final TextView t = text(a, "", 22, Main.TEXT, true);
        box.addView(t);
        final TextView hint = text(a, "Apaga la música y di la frase con tu voz normal, como lo harás en el carro.", 15, Main.SOFT, false);
        hint.setPadding(0, (int) (8 * s), 0, (int) (16 * s));
        box.addView(hint);
        FrameLayout barBg = new FrameLayout(a);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(6 * s);
        bg.setColor(Main.LIGHT ? 0x1A000000 : 0x26FFFFFF);
        barBg.setBackground(bg);
        final View bar = new View(a);
        GradientDrawable fg = new GradientDrawable();
        fg.setCornerRadius(6 * s);
        fg.setColor(Maoz.PURPLE);
        bar.setBackground(fg);
        barBg.addView(bar, new FrameLayout.LayoutParams(0, -1));
        box.addView(barBg, new LinearLayout.LayoutParams(-1, (int) (12 * s)));
        final AlertDialog d = new TB(a, Main.dlg()).setTitle("Enseñarle tu voz a Jarvis").setView(box)
            .setNegativeButton("Cancelar", null).create();
        final List<float[][]> got = new ArrayList<float[][]>();
        final float[] floorSum = {0};
        final boolean[] cancelled = {false};
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface di) { cancelled[0] = true; ui.postDelayed(new Runnable() { public void run() { armWake(); } }, 800); }
        });
        d.show();
        final Runnable[] step = new Runnable[1];
        step[0] = new Runnable() { public void run() {
            if (cancelled[0]) return;
            t.setText("Di «Hola Jarvis»  (" + (got.size() + 1) + " de 3)");
            WakeWord.recordOnce(new WakeWord.EnrollCb() {
                public void onLevel(float lv) {
                    ViewGroup.LayoutParams l = bar.getLayoutParams();
                    l.width = (int) (((View) bar.getParent()).getWidth() * lv);
                    bar.setLayoutParams(l);
                }
                public void onDone(float[][] seg, String err) {
                    if (cancelled[0]) return;
                    if (seg == null) { hint.setText(err); ui.postDelayed(step[0], 1200); return; }
                    got.add(seg);
                    floorSum[0] += WakeWord.lastFloor;
                    hint.setText("¡Bien! " + (got.size() < 3 ? "Otra vez…" : ""));
                    if (got.size() < 3) { ui.postDelayed(step[0], 700); return; }
                    SharedPreferences p = a.getSharedPreferences("launcher", 0);
                    try {
                        WakeWord.save(a, got, WakeWord.calibrate(got, p.getInt(P_SENS, 2)), floorSum[0] / got.size());
                        p.edit().putBoolean(P_WAKE, true).apply();
                        t.setText("¡Listo!");
                        hint.setText("Jarvis ya conoce tu voz. Cierra esto y di «Hola Jarvis» para probar.");
                        speak(a, "Listo, " + name(a) + ". Ya conozco tu voz.", false, false);
                    } catch (Throwable e) {
                        hint.setText("No pude guardar: " + e.getMessage());
                    }
                }
            });
        } };
        ui.postDelayed(step[0], 500);
    }

    // ───────────────────────── piezas de la interfaz ─────────────────────────

    static TextView text(Context a, String t, int sp, int color, boolean bold) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    static TextView pill(Context a, float s, String label, boolean primary, final Runnable r) {
        TextView v = text(a, label, 16, primary ? Color.WHITE : Main.TEXT, true);
        v.setPadding((int) (20 * s), (int) (12 * s), (int) (20 * s), (int) (12 * s));
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(24 * s);
        g.setColor(primary ? Maoz.PURPLE : (Main.LIGHT ? 0x1A000000 : 0x1FFFFFFF));
        if (!primary) g.setStroke(Math.max(1, (int) s), Main.LIGHT ? 0x22000000 : 0x33FFFFFF);
        v.setBackground(g);
        v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { r.run(); } });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, -2);
        l.leftMargin = l.rightMargin = (int) (5 * s);
        v.setLayoutParams(l);
        return v;
    }

    private static TextView button(Context a, float s, String label, final Runnable r) {
        TextView v = pill(a, s, label, false, r);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2);
        l.topMargin = (int) (12 * s);
        v.setLayoutParams(l);
        v.setGravity(Gravity.CENTER);
        return v;
    }

    private static LinearLayout switchRow(Context a, float s, String title, String sub, Switch sw) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.addView(text(a, title, 16, Main.TEXT, true));
        c.addView(text(a, sub, 13, Main.MUTED, false));
        r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(sw);
        return r;
    }

    // ───────────────────────── el orbe animado ─────────────────────────

    /** Núcleo brillante, anillos que giran y una onda que late con la voz. Se dibuja solo mientras está a la vista. */
    static final class Orb extends View {
        static final int IDLE = 0, LISTEN = 1, THINK = 2, SPEAK = 3;
        int mode = IDLE;
        float level, shown;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();
        private final long t0 = SystemClock.uptimeMillis();

        Orb(Context c) {
            super(c);
            ring.setStyle(Paint.Style.STROKE);
            ring.setStrokeCap(Paint.Cap.ROUND);
            setLayerType(LAYER_TYPE_HARDWARE, null);
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, R = Math.min(w, h) / 2;
            float t = (SystemClock.uptimeMillis() - t0) / 1000f;
            float target = mode == LISTEN ? level : mode == SPEAK ? 0.45f + 0.35f * (float) Math.abs(Math.sin(t * 7.3) * Math.sin(t * 3.1)) : mode == THINK ? 0.25f : 0.08f;
            shown += (target - shown) * 0.18f;
            int violet = 0xFF8E5CF7, cyan = 0xFF5CE1F7;
            // halo
            float halo = R * (0.78f + 0.2f * shown);
            p.setShader(new RadialGradient(cx, cy, halo, new int[]{0x668E5CF7, 0x228E5CF7, 0x008E5CF7}, new float[]{0.3f, 0.7f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, halo, p);
            // núcleo
            float core = R * (0.36f + 0.06f * shown + 0.015f * (float) Math.sin(t * 2.2));
            p.setShader(new LinearGradient(cx - core, cy - core, cx + core, cy + core, violet, cyan, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, core, p);
            p.setShader(new RadialGradient(cx - core * 0.35f, cy - core * 0.4f, core, new int[]{0x99FFFFFF, 0x00FFFFFF}, null, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, core, p);
            p.setShader(null);
            // anillos que giran
            float speed = mode == THINK ? 3f : mode == IDLE ? 0.6f : 1.4f;
            for (int i = 0; i < 3; i++) {
                float rr = R * (0.5f + 0.12f * i) + R * 0.05f * shown;
                rf.set(cx - rr, cy - rr, cx + rr, cy + rr);
                ring.setStrokeWidth(R * (0.028f - i * 0.006f));
                ring.setColor(i == 1 ? (cyan & 0x00FFFFFF) | 0xCC000000 : (violet & 0x00FFFFFF) | 0xDD000000);
                float start = (t * 60 * speed * (i % 2 == 0 ? 1 : -1.3f) + i * 70) % 360;
                c.drawArc(rf, start, 70 + 30 * i, false, ring);
                c.drawArc(rf, start + 180, 40 + 20 * i, false, ring);
            }
            // onda de voz
            if (shown > 0.12f) {
                float wr = R * (0.88f + 0.1f * shown);
                ring.setStrokeWidth(R * 0.012f);
                ring.setColor(((int) (Math.min(1, shown) * 200) << 24) | 0xFFFFFF);
                c.drawCircle(cx, cy, wr * (0.96f + 0.04f * (float) Math.sin(t * 9)), ring);
            }
            if (getParent() != null && getWindowVisibility() == VISIBLE) postInvalidateOnAnimation();
        }
    }
}
