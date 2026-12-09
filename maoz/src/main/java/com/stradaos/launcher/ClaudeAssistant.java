package com.stradaos.launcher;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * MAOZ: Claude dentro del launcher. Se habla con él (micrófono o «Oye Claude»), responde con voz y puede manejar
 * el launcher: abrir apps, navegar, buscar la gasolinera más cercana, controlar la música, abrir CarPlay y cambiar el tema.
 * Usa la API de mensajes de Claude con una API key de la Consola de Anthropic (no la suscripción de claude.ai).
 * La clave se entrega desde el celular escaneando un QR (página local en la misma red Wi-Fi) o escribiéndola aquí.
 */
final class ClaudeAssistant {
    private ClaudeAssistant() { }

    static final String KEY = "claude_key";
    static final String WAKE = "claude_wake";
    private static final String MODEL = "claude-opus-5-5";
    private static final int MAX_TOOL_ROUNDS = 6;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    /** Conversación de esta sesión (se guarda la respuesta completa de Claude en cada turno, sin recortarla). */
    private static JSONArray history = new JSONArray();
    private static final Object LOCK = new Object();

    private static TextToSpeech tts;
    private static boolean ttsReady;
    private static AlertDialog dialog;
    private static TextView status, log;
    private static ImageView micIc;
    private static SpeechRecognizer rec;
    private static boolean busy;

    static boolean hasKey(SharedPreferences p) { return p.getString(KEY, "").trim().length() > 20; }

    // ───────────────────────── abrir ─────────────────────────

    static void open(final Main a, final SharedPreferences p) {
        if (!hasKey(p)) { setup(a, p, null); return; }
        if (!askMic(a)) return;
        initTts(a);
        if (dialog != null && dialog.isShowing()) { listen(a, p); return; }
        float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * s);
        box.setPadding(pad, pad, pad, pad);
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        micIc = new ImageView(a);
        micIc.setImageBitmap(icon(a, "auto_awesome"));
        micIc.setColorFilter(Color.WHITE);
        micIc.setBackground(circle(Maoz.PURPLE));
        int ip = (int) (14 * s);
        micIc.setPadding(ip, ip, ip, ip);
        micIc.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(a, p); } });
        top.addView(micIc, new LinearLayout.LayoutParams((int) (64 * s), (int) (64 * s)));
        status = new TextView(a);
        status.setTextSize(20);
        status.setTextColor(Main.TEXT);
        status.setPadding((int) (16 * s), 0, 0, 0);
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);
        ScrollView sv = new ScrollView(a);
        log = new TextView(a);
        log.setTextSize(16);
        log.setTextColor(Main.SOFT);
        log.setPadding(0, (int) (12 * s), 0, 0);
        sv.addView(log);
        box.addView(sv, new LinearLayout.LayoutParams(-1, (int) (220 * s)));
        dialog = new AlertDialog.Builder(a, Main.dlg())
            .setTitle("Claude")
            .setView(box)
            .setPositiveButton("Hablar", null)
            .setNeutralButton("Ajustes", null)
            .setNegativeButton("Cerrar", null)
            .create();
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            public void onShow(android.content.DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { listen(a, p); }
                });
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { settings(a, p); }
                });
            }
        });
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) {
                stopListening();
                if (tts != null) tts.stop();
                dialog = null;
                resumeWake(a, p);
            }
        });
        dialog.show();
        listen(a, p);
    }

    /** «Oye Claude» con lo que se dijo después: se manda directo. */
    static void openWith(Main a, SharedPreferences p, String said) {
        open(a, p);
        if (said != null && said.trim().length() > 0 && dialog != null) send(a, p, said.trim());
    }

    private static boolean askMic(Main a) {
        if (Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 4207);
            return false;
        }
        return true;
    }

    private static void setStatus(String t) { if (status != null) status.setText(t); }

    private static void addLog(String who, String t) {
        if (log == null) return;
        CharSequence old = log.getText();
        String line = who + ": " + t;
        log.setText(old.length() == 0 ? line : old + "\n\n" + line);
    }

    // ───────────────────────── voz ─────────────────────────

    private static void initTts(Context c) {
        if (tts != null) return;
        tts = new TextToSpeech(c.getApplicationContext(), new TextToSpeech.OnInitListener() {
            public void onInit(int st) {
                if (st != TextToSpeech.SUCCESS) return;
                int r = tts.setLanguage(new Locale("es", "US"));
                if (r < 0) tts.setLanguage(new Locale("es", "ES"));
                ttsReady = true;
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static void speak(String t) {
        if (tts != null && ttsReady) tts.speak(t, TextToSpeech.QUEUE_FLUSH, null);
    }

    private static Intent recIntent(boolean partial) {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-EC");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-EC");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, partial);
        return i;
    }

    private static void stopListening() {
        if (rec != null) { try { rec.destroy(); } catch (Throwable ignored) { } rec = null; }
    }

    private static void listen(final Main a, final SharedPreferences p) {
        if (busy) return;
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            setStatus("Esta pantalla no tiene reconocimiento de voz. Instala o actualiza la app de Google.");
            return;
        }
        pauseWake();
        if (tts != null) tts.stop();
        stopListening();
        rec = SpeechRecognizer.createSpeechRecognizer(a);
        rec.setRecognitionListener(new Listener() {
            public void onReadyForSpeech(Bundle b) { setStatus("Te escucho…"); }
            public void onError(int e) {
                setStatus(e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "No te escuché. Toca el ícono para hablar." : e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    ? "Sin internet para reconocer la voz." : "No pude escuchar (" + e + ").");
            }
            public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r == null || r.isEmpty()) { setStatus("No te escuché."); return; }
                send(a, p, r.get(0));
            }
        });
        rec.startListening(recIntent(false));
    }

    // ───────────────────────── Claude ─────────────────────────

    private static void send(final Main a, final SharedPreferences p, final String text) {
        if (busy) return;
        busy = true;
        addLog("Tú", text);
        setStatus("Pensando…");
        final Context c = a.getApplicationContext();
        new Thread(new Runnable() { public void run() {
            String reply, err = null;
            try { reply = converse(a, p, c, text); }
            catch (Throwable e) { reply = null; err = e.getMessage() != null ? e.getMessage() : e.toString(); }
            final String fr = reply, fe = err;
            ui.post(new Runnable() { public void run() {
                busy = false;
                if (fe != null) { setStatus("No pude responder"); addLog("Error", fe); return; }
                setStatus("Toca el ícono para hablar");
                if (fr != null && fr.length() > 0) { addLog("Claude", fr); speak(fr); }
            }});
        }}, "MaozClaude").start();
    }

    private static String systemPrompt(SharedPreferences p) {
        String name = p.getString("user_name", "").trim();
        return "Eres Claude, el asistente de voz dentro de MAOZ, el launcher de la pantalla Android de un Chevrolet Sail 1.4 en Ecuador."
            + (name.length() > 0 ? " La persona que conduce se llama " + name + "." : "")
            + " Es visitador médico y se mueve por Guayaquil, Manta y Puerto Viejo."
            + " Responde en español, en una o dos frases cortas, porque tu respuesta se lee en voz alta mientras conduce:"
            + " sin listas, sin markdown, sin emojis."
            + " Cuando te pida hacer algo en la pantalla, usa las herramientas en vez de explicar cómo hacerlo."
            + " Si una herramienta falla, dilo en una frase y ofrece una alternativa."
            + " No le pidas que mire la pantalla ni que escriba mientras conduce.";
    }

    private static JSONArray tools() throws Exception {
        JSONArray t = new JSONArray();
        t.put(tool("open_app", "Abre una app instalada en la pantalla del carro por su nombre (por ejemplo Spotify, Waze, Bluetooth, Radio, Cámara, Ajustes).",
            props().put("name", str("Nombre de la app tal como lo diría la persona")), "name"));
        t.put(tool("navigate", "Busca un lugar y empieza a guiar con voz en el mapa de MAOZ (por ejemplo «Mall del Sol», «Hospital Luis Vernaza», «Manta»).",
            props().put("destination", str("Lugar, dirección o ciudad de destino")), "destination"));
        t.put(tool("navigate_nearest", "Guía al lugar más cercano de una categoría, usando el mapa sin conexión.",
            props().put("category", new JSONObject().put("type", "string").put("enum", new JSONArray().put("fuel").put("health").put("parking").put("food"))
                .put("description", "fuel = gasolinera, health = hospital/farmacia/clínica, parking = parqueadero, food = comida")), "category"));
        t.put(tool("media", "Controla la música que suena (Spotify por Bluetooth u otra app).",
            props().put("action", new JSONObject().put("type", "string").put("enum", new JSONArray().put("play").put("pause").put("next").put("previous"))), "action"));
        t.put(tool("open_carplay", "Abre CarPlay (la app T-Link de la pantalla) para el iPhone.", props(), null));
        t.put(tool("set_theme", "Cambia el tema de MAOZ a oscuro o claro.",
            props().put("mode", new JSONObject().put("type", "string").put("enum", new JSONArray().put("dark").put("light"))), "mode"));
        return t;
    }

    private static JSONObject props() { return new JSONObject(); }
    private static JSONObject str(String d) throws Exception { return new JSONObject().put("type", "string").put("description", d); }

    private static JSONObject tool(String name, String desc, JSONObject props, String required) throws Exception {
        JSONObject schema = new JSONObject().put("type", "object").put("properties", props).put("additionalProperties", false);
        schema.put("required", required == null ? new JSONArray() : new JSONArray().put(required));
        return new JSONObject().put("name", name).put("description", desc).put("strict", true).put("input_schema", schema);
    }

    /** Un turno completo: manda lo dicho, ejecuta las herramientas que pida Claude y devuelve el texto final. */
    private static String converse(Main a, SharedPreferences p, Context c, String text) throws Exception {
        synchronized (LOCK) {
            history.put(new JSONObject().put("role", "user").put("content", text));
            trimHistory();
            for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
                JSONObject r = call(p, c);
                String stop = r.optString("stop_reason");
                if ("refusal".equals(stop)) return "Prefiero no ayudar con eso.";
                JSONArray content = r.getJSONArray("content");
                history.put(new JSONObject().put("role", "assistant").put("content", content));
                StringBuilder said = new StringBuilder();
                JSONArray results = new JSONArray();
                for (int i = 0; i < content.length(); i++) {
                    JSONObject b = content.getJSONObject(i);
                    String type = b.optString("type");
                    if ("text".equals(type)) said.append(b.optString("text"));
                    else if ("tool_use".equals(type)) {
                        String out;
                        boolean error = false;
                        try { out = runTool(a, p, b.getString("name"), b.optJSONObject("input")); }
                        catch (Throwable e) { out = "Error: " + e.getMessage(); error = true; }
                        JSONObject tr = new JSONObject().put("type", "tool_result").put("tool_use_id", b.getString("id")).put("content", out);
                        if (error) tr.put("is_error", true);
                        results.put(tr);
                    }
                }
                if (!"tool_use".equals(stop) || results.length() == 0) return said.toString().trim();
                history.put(new JSONObject().put("role", "user").put("content", results));
            }
            return "Listo.";
        }
    }

    /** Conserva los últimos turnos completos (empezando siempre en un mensaje de texto de la persona). */
    private static void trimHistory() throws Exception {
        if (history.length() <= 24) return;
        int start = history.length() - 24;
        while (start < history.length()) {
            JSONObject m = history.getJSONObject(start);
            if ("user".equals(m.optString("role")) && m.opt("content") instanceof String) break;
            start++;
        }
        JSONArray keep = new JSONArray();
        for (int i = start; i < history.length(); i++) keep.put(history.get(i));
        history = keep;
    }

    private static JSONObject call(SharedPreferences p, Context c) throws Exception {
        Net.init(c);
        HttpURLConnection h = Net.open("https://api.anthropic.com/v1/messages", 90000);
        try {
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("Content-Type", "application/json");
            h.setRequestProperty("x-api-key", p.getString(KEY, "").trim());
            h.setRequestProperty("anthropic-version", "2026-10-21");
            h.setRequestProperty("anthropic-beta", "server-side-fallback-2026-07-01");
            JSONObject body = new JSONObject();
            body.put("model", MODEL);
            body.put("max_tokens", 4000);
            body.put("output_config", new JSONObject().put("effort", "low"));   // respuestas habladas y cortas
            body.put("fallbacks", "default");
            body.put("system", systemPrompt(p));
            body.put("tools", tools());
            body.put("messages", history);
            OutputStream o = h.getOutputStream();
            o.write(body.toString().getBytes("UTF-8"));
            o.close();
            int code = h.getResponseCode();
            String resp = read(code >= 400 ? h.getErrorStream() : h.getInputStream());
            if (code == 401 || code == 403) throw new Exception("La API key no es válida. Cámbiala en Claude → Ajustes.");
            if (code == 429) throw new Exception("Claude está ocupado o la cuenta no tiene saldo. Intenta más tarde.");
            if (code == 529) throw new Exception("Claude está saturado en este momento. Intenta en un rato.");
            if (code >= 400) {
                String msg = resp;
                try { msg = new JSONObject(resp).getJSONObject("error").optString("message", resp); } catch (Throwable ignored) { }
                throw new Exception("HTTP " + code + ": " + msg);
            }
            return new JSONObject(resp);
        } catch (java.net.UnknownHostException e) {
            throw new Exception("Sin internet. Comparte datos desde el celular.");
        } finally {
            h.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return new String(b.toByteArray(), "UTF-8");
    }

    // ───────────────────────── herramientas ─────────────────────────

    private static String runTool(final Main a, final SharedPreferences p, String name, JSONObject in) throws Exception {
        if (in == null) in = new JSONObject();
        if ("open_app".equals(name)) {
            final ResolveInfo r = findApp(a, in.optString("name"));
            if (r == null) return "No encontré una app llamada «" + in.optString("name") + "».";
            onUi(new Runnable() { public void run() {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(r.activityInfo.packageName, r.activityInfo.name);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                closeDialog();
                a.startActivity(i);
            }});
            return "Abierta: " + r.loadLabel(a.getPackageManager());
        }
        if ("navigate".equals(name) || "navigate_nearest".equals(name)) {
            final boolean nearest = "navigate_nearest".equals(name);
            final String q = nearest ? in.optString("category") : in.optString("destination");
            final String[] out = new String[1];
            final CountDownLatch done = new CountDownLatch(1);
            onUi(new Runnable() { public void run() {
                a.maozNavigate(nearest ? null : q, nearest ? q : null, new Main.MaozDone() {
                    public void on(String result) { out[0] = result; done.countDown(); }
                });
            }});
            if (!done.await(25, TimeUnit.SECONDS)) return "La búsqueda tardó demasiado.";
            if (out[0] != null && out[0].startsWith("Guiando")) onUi(new Runnable() { public void run() { closeDialog(); } });
            return out[0];
        }
        if ("media".equals(name)) {
            String act = in.optString("action");
            int code = "pause".equals(act) ? KeyEvent.KEYCODE_MEDIA_PAUSE : "next".equals(act) ? KeyEvent.KEYCODE_MEDIA_NEXT
                : "previous".equals(act) ? KeyEvent.KEYCODE_MEDIA_PREVIOUS : KeyEvent.KEYCODE_MEDIA_PLAY;
            AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
            long t = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
            return "Hecho: " + act;
        }
        if ("open_carplay".equals(name)) {
            onUi(new Runnable() { public void run() { closeDialog(); a.maozFn("carplay"); } });
            return "CarPlay abierto.";
        }
        if ("set_theme".equals(name)) {
            final boolean light = "light".equals(in.optString("mode"));
            onUi(new Runnable() { public void run() { a.maozTheme(light); } });
            return light ? "Tema claro puesto." : "Tema oscuro puesto.";
        }
        return "Herramienta desconocida: " + name;
    }

    private static void onUi(Runnable r) { ui.post(r); }

    private static void closeDialog() { if (dialog != null) try { dialog.dismiss(); } catch (Throwable ignored) { } }

    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static ResolveInfo findApp(Context c, String name) {
        String q = norm(name);
        if (q.length() == 0) return null;
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            if (c.getPackageName().equals(r.activityInfo.packageName)) continue;
            String l = norm(String.valueOf(r.loadLabel(pm)));
            int sc = l.equals(q) ? 3 : l.startsWith(q) ? 2 : (l.contains(q) || q.contains(l) && l.length() > 2) ? 1 : 0;
            if (sc > bestScore) { bestScore = sc; best = r; }
        }
        return best;
    }

    // ───────────────────────── «Oye Claude» ─────────────────────────

    private static SpeechRecognizer wakeRec;
    private static boolean wakeOn;
    private static Main wakeHost;

    static void resumeWake(final Main a, final SharedPreferences p) {
        if (!p.getBoolean(WAKE, false) || !hasKey(p) || dialog != null) return;
        if (Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return;
        if (!SpeechRecognizer.isRecognitionAvailable(a)) return;
        wakeOn = true;
        wakeHost = a;
        wakeLoop(a, p);
    }

    static void pauseWake() {
        wakeOn = false;
        if (wakeRec != null) { try { wakeRec.destroy(); } catch (Throwable ignored) { } wakeRec = null; }
    }

    private static void wakeLoop(final Main a, final SharedPreferences p) {
        if (!wakeOn || wakeHost != a) return;
        if (wakeRec != null) { try { wakeRec.destroy(); } catch (Throwable ignored) { } }
        wakeRec = SpeechRecognizer.createSpeechRecognizer(a);
        wakeRec.setRecognitionListener(new Listener() {
            public void onError(int e) { again(e == SpeechRecognizer.ERROR_NETWORK ? 15000 : 800); }
            public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                String said = r == null || r.isEmpty() ? "" : r.get(0);
                String n = norm(said);
                int k = wakeIndex(n);
                if (k >= 0) {
                    pauseWake();
                    String rest = n.substring(k).replaceFirst("^(claude|cloud|clod|clau|claud)\\s*", "");
                    openWith(a, p, rest);
                    return;
                }
                again(300);
            }
            private void again(long ms) { ui.postDelayed(new Runnable() { public void run() { wakeLoop(a, p); } }, ms); }
        });
        try { wakeRec.startListening(recIntent(false)); } catch (Throwable ignored) { }
    }

    /** Posición de «claude» si lo dicho empieza con «oye/hey/ok claude» (o así lo entiende el reconocedor). */
    static int wakeIndex(String n) {
        String[] calls = {"claude", "cloud", "clod", "claud", "clau"};
        for (String w : calls) {
            for (String pre : new String[]{"oye ", "hey ", "ey ", "ok ", "okay ", "hola ", ""}) {
                if (n.startsWith(pre + w)) return pre.length();
            }
        }
        return -1;
    }

    // ───────────────────────── ajustes e inicio de sesión ─────────────────────────

    private static void settings(final Main a, final SharedPreferences p) {
        final boolean wake = p.getBoolean(WAKE, false);
        String[] items = {
            "Cambiar la API key",
            wake ? "Desactivar «Oye Claude»" : "Activar «Oye Claude» (escucha continua, usa datos)",
            "Borrar la conversación",
            "Cerrar sesión (borrar la API key)"
        };
        new AlertDialog.Builder(a, Main.dlg()).setTitle("Claude · Ajustes").setItems(items, new android.content.DialogInterface.OnClickListener() {
            public void onClick(android.content.DialogInterface d, int w) {
                if (w == 0) { closeDialog(); setup(a, p, null); }
                else if (w == 1) {
                    p.edit().putBoolean(WAKE, !wake).apply();
                    setStatus(!wake ? "«Oye Claude» activado: funciona con MAOZ en pantalla." : "«Oye Claude» desactivado.");
                }
                else if (w == 2) { synchronized (LOCK) { history = new JSONArray(); } if (log != null) log.setText(""); }
                else { p.edit().remove(KEY).putBoolean(WAKE, false).apply(); closeDialog(); }
            }
        }).show();
    }

    private static KeyServer server;

    /** Inicio de sesión fácil: QR para mandar la clave desde el celular, o escribirla aquí. */
    static void setup(final Main a, final SharedPreferences p, final Runnable after) {
        float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * s);
        box.setPadding(pad, pad / 2, pad, 0);
        TextView info = new TextView(a);
        info.setTextColor(Main.SOFT);
        info.setTextSize(15);
        info.setText("Claude en MAOZ usa una API key de la Consola de Anthropic (console.anthropic.com → API Keys). "
            + "La suscripción de la app Claude no sirve aquí y el uso se cobra aparte en la Consola.\n\n"
            + "1. Conecta la pantalla al Wi-Fi o punto de acceso del celular.\n"
            + "2. Escanea este código con la cámara del celular y pega ahí tu API key.");
        box.addView(info);
        final ImageView qr = new ImageView(a);
        final TextView url = new TextView(a);
        url.setTextColor(Main.TEXT);
        url.setTextSize(15);
        url.setGravity(Gravity.CENTER);
        String ip = localIp(a);
        final AlertDialog[] dlg = new AlertDialog[1];
        if (ip != null) {
            stopServer();
            server = new KeyServer(p, new Runnable() { public void run() {
                ui.post(new Runnable() { public void run() {
                    if (dlg[0] != null) try { dlg[0].dismiss(); } catch (Throwable ignored) { }
                    a.maozToast("Claude listo. Toca el botón de Claude para hablar.");
                    if (after != null) after.run();
                }});
            }});
            if (server.start()) {
                String u = "http://" + ip + ":" + server.port + "/" + server.token;
                qr.setImageBitmap(Main.maozQr(u, (int) (200 * s)));
                url.setText(u);
            } else {
                url.setText("No se pudo abrir la página local. Escribe la clave abajo.");
            }
        } else {
            url.setText("La pantalla no está en una red Wi-Fi. Conéctala al punto de acceso del celular o escribe la clave abajo.");
        }
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams((int) (200 * s), (int) (200 * s));
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        qlp.topMargin = (int) (10 * s);
        box.addView(qr, qlp);
        box.addView(url);
        final EditText key = new EditText(a);
        key.setHint("…o pega aquí la API key (sk-ant-…)");
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setTextColor(Main.TEXT);
        key.setHintTextColor(Main.MUTED);
        box.addView(key);
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(a, Main.dlg())
            .setTitle("Iniciar sesión en Claude")
            .setView(sv)
            .setPositiveButton("Guardar", new android.content.DialogInterface.OnClickListener() {
                public void onClick(android.content.DialogInterface d, int w) {
                    String k = key.getText().toString().trim();
                    if (k.length() > 20) {
                        p.edit().putString(KEY, k).apply();
                        a.maozToast("Claude listo.");
                        if (after != null) after.run();
                    }
                }
            })
            .setNegativeButton("Cancelar", null)
            .create();
        dlg[0].setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) { stopServer(); }
        });
        dlg[0].show();
    }

    private static void stopServer() { if (server != null) { server.stop(); server = null; } }

    /** Dirección de la pantalla en la red local (Wi-Fi o punto de acceso del celular). */
    static String localIp(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            int ip = wm != null && wm.getConnectionInfo() != null ? wm.getConnectionInfo().getIpAddress() : 0;
            if (ip != 0) return (ip & 255) + "." + ((ip >> 8) & 255) + "." + ((ip >> 16) & 255) + "." + ((ip >> 24) & 255);
        } catch (Throwable ignored) { }
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress ad : Collections.list(ni.getInetAddresses())) {
                    String h = ad.getHostAddress();
                    if (h != null && h.indexOf(':') < 0 && (h.startsWith("192.168.") || h.startsWith("10.") || h.startsWith("172."))) return h;
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    /** Página mínima en la red local: el celular abre el enlace del QR, pega la clave y la pantalla la guarda. */
    static final class KeyServer {
        final SharedPreferences prefs;
        final Runnable onSaved;
        final String token;
        int port;
        private ServerSocket ss;
        private volatile boolean running;

        KeyServer(SharedPreferences p, Runnable done) {
            prefs = p;
            onSaved = done;
            byte[] r = new byte[9];
            new SecureRandom().nextBytes(r);
            StringBuilder b = new StringBuilder();
            for (byte x : r) b.append(Integer.toHexString((x & 0xFF) | 0x100).substring(1));
            token = b.toString();
        }

        boolean start() {
            for (int pt = 8765; pt < 8775; pt++) {
                try { ss = new ServerSocket(pt); port = pt; break; } catch (Throwable ignored) { }
            }
            if (ss == null) return false;
            running = true;
            new Thread(new Runnable() { public void run() {
                while (running) {
                    try {
                        Socket so = ss.accept();
                        so.setSoTimeout(15000);
                        handle(so);
                    } catch (Throwable ignored) { }
                }
            }}, "MaozClaveClaude").start();
            return true;
        }

        void stop() {
            running = false;
            try { if (ss != null) ss.close(); } catch (Throwable ignored) { }
        }

        private void handle(Socket so) throws Exception {
            try {
                BufferedReader in = new BufferedReader(new InputStreamReader(so.getInputStream(), "UTF-8"));
                String first = in.readLine();
                if (first == null) return;
                String[] parts = first.split(" ");
                String path = parts.length > 1 ? parts[1] : "/";
                int len = 0;
                String line;
                while ((line = in.readLine()) != null && line.length() > 0) {
                    if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) len = Integer.parseInt(line.substring(15).trim());
                }
                boolean ok = path.equals("/" + token);
                String html;
                if (!ok) html = page("Enlace no válido", "Vuelve a escanear el código de la pantalla.", false);
                else if ("POST".equals(parts[0])) {
                    char[] buf = new char[Math.min(len, 4096)];
                    int got = 0;
                    while (got < buf.length) { int n = in.read(buf, got, buf.length - got); if (n < 0) break; got += n; }
                    String body = new String(buf, 0, got);
                    String key = "";
                    for (String kv : body.split("&")) if (kv.startsWith("key=")) key = URLDecoder.decode(kv.substring(4), "UTF-8").trim();
                    if (key.length() > 20) {
                        prefs.edit().putString(KEY, key).apply();
                        html = page("¡Listo!", "MAOZ ya puede hablar con Claude. Puedes cerrar esta página.", false);
                        running = false;
                        try { ss.close(); } catch (Throwable ignored) { }
                        onSaved.run();
                    } else html = page("Falta la clave", "Pega la API key completa (empieza con sk-ant-).", true);
                } else html = page("Claude en MAOZ", "Pega tu API key de la Consola de Anthropic. Se guarda solo en la pantalla del carro.", true);
                byte[] out = html.getBytes("UTF-8");
                OutputStream o = so.getOutputStream();
                o.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + out.length
                    + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
                o.write(out);
                o.flush();
            } finally {
                try { so.close(); } catch (Throwable ignored) { }
            }
        }

        private String page(String title, String msg, boolean form) {
            return "<!DOCTYPE html><html lang=es><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'>"
                + "<title>MAOZ · Claude</title><style>body{font-family:-apple-system,system-ui,sans-serif;background:#140e24;color:#f4f1fb;"
                + "margin:0;padding:28px}h1{font-size:24px}p{color:#cfc6e6;line-height:1.5}input{width:100%;box-sizing:border-box;padding:14px;"
                + "font-size:16px;border-radius:12px;border:1px solid #6b55b0;background:#22163f;color:#fff}button{margin-top:14px;width:100%;"
                + "padding:14px;font-size:17px;border:0;border-radius:12px;background:#8e5cf7;color:#fff}a{color:#b99cff}</style></head><body>"
                + "<h1>" + title + "</h1><p>" + msg + "</p>"
                + (form ? "<form method=post><input name=key type=password autocomplete=off placeholder='sk-ant-…' required>"
                    + "<button type=submit>Guardar en MAOZ</button></form>"
                    + "<p>¿No tienes una? Créala en <a href='https://console.anthropic.com/settings/keys'>console.anthropic.com</a> → API Keys.</p>" : "")
                + "</body></html>";
        }
    }

    // ───────────────────────── utilidades ─────────────────────────

    private static Bitmap icon(Context c, String name) {
        try { return android.graphics.BitmapFactory.decodeStream(c.getAssets().open("ic/" + name + ".png")); } catch (Throwable e) { return null; }
    }

    private static android.graphics.drawable.GradientDrawable circle(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** RecognitionListener con métodos vacíos. */
    private abstract static class Listener implements RecognitionListener {
        public void onReadyForSpeech(Bundle b) { }
        public void onBeginningOfSpeech() { }
        public void onRmsChanged(float v) { }
        public void onBufferReceived(byte[] b) { }
        public void onEndOfSpeech() { }
        public void onPartialResults(Bundle b) { }
        public void onEvent(int t, Bundle b) { }
    }
}
