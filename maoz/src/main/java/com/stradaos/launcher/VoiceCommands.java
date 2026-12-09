package com.stradaos.launcher;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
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
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MAOZ: comandos de voz sin inteligencia artificial y sin cuentas.
 * El reconocimiento lo hace el servicio de voz de la pantalla (se le pide trabajar sin conexión si tiene el idioma
 * descargado); lo que se dijo se compara aquí con una lista fija de órdenes. No hay nada escuchando en segundo plano:
 * solo escucha cuando se toca el botón «Voz», y al cerrar se libera todo (poca RAM).
 */
final class VoiceCommands {
    private VoiceCommands() { }

    static final int REQ_MIC = 4207;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static AlertDialog dialog;
    private static SpeechRecognizer rec;
    private static TextView status, said;
    private static ImageView micIc;

    static final String HELP =
        "• «Abre Spotify», «abre CarPlay», «abre la cámara», «abre Waze»…\n"
        + "• «Llévame a Manta», «ve a Avenida Quito», «llévame a casa»\n"
        + "• «Gasolinera más cercana», «farmacia cercana», «parqueadero»\n"
        + "• «Cancela la ruta»\n"
        + "• «Volumen a 20», «sube el volumen a 40», «baja el volumen», «silencio»\n"
        + "• «Pausa», «reproduce», «siguiente», «anterior»\n"
        + "• «Tema claro», «tema oscuro»";

    static void open(final Main a) {
        if (dialog != null) { listen(a); return; }
        if (Build.VERSION.SDK_INT >= 23 && a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        float s = a.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * s);
        box.setPadding(pad, pad, pad, pad);
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        micIc = new ImageView(a);
        micIc.setImageBitmap(icon(a, "mic"));
        micIc.setColorFilter(Color.WHITE);
        micIc.setBackground(circle(Maoz.PURPLE));
        int ip = (int) (14 * s);
        micIc.setPadding(ip, ip, ip, ip);
        micIc.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { listen(a); } });
        top.addView(micIc, new LinearLayout.LayoutParams((int) (64 * s), (int) (64 * s)));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (16 * s), 0, 0, 0);
        status = new TextView(a);
        status.setTextSize(20);
        status.setTextColor(Main.TEXT);
        col.addView(status);
        said = new TextView(a);
        said.setTextSize(16);
        said.setTextColor(Main.SOFT);
        col.addView(said);
        top.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);
        ScrollView sv = new ScrollView(a);
        TextView help = new TextView(a);
        help.setTextSize(15);
        help.setTextColor(Main.MUTED);
        help.setPadding(0, (int) (14 * s), 0, 0);
        help.setText("Puedes decir:\n" + HELP);
        sv.addView(help);
        box.addView(sv, new LinearLayout.LayoutParams(-1, (int) (200 * s)));
        dialog = new AlertDialog.Builder(a, Main.dlg())
            .setTitle("Comandos de voz")
            .setView(box)
            .setPositiveButton("Hablar", null)
            .setNegativeButton("Cerrar", null)
            .create();
        dialog.setOnShowListener(new android.content.DialogInterface.OnShowListener() {
            public void onShow(android.content.DialogInterface d) {
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    public void onClick(View v) { listen(a); }
                });
            }
        });
        dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            public void onDismiss(android.content.DialogInterface d) {
                stop();
                dialog = null; status = null; said = null; micIc = null;
            }
        });
        dialog.show();
        listen(a);
    }

    private static void setStatus(String t) { if (status != null) status.setText(t); }

    private static void stop() {
        if (rec != null) { try { rec.destroy(); } catch (Throwable ignored) { } rec = null; }
    }

    private static void close() {
        final AlertDialog d = dialog;
        if (d == null) return;
        ui.postDelayed(new Runnable() { public void run() {
            if (d == dialog) try { d.dismiss(); } catch (Throwable ignored) { }
        } }, 900);
    }

    private static void listen(final Main a) {
        if (!SpeechRecognizer.isRecognitionAvailable(a)) {
            setStatus("Esta pantalla no tiene reconocimiento de voz.");
            if (said != null) said.setText("Instala o actualiza la app «Google» (o «Servicios de voz de Google»).");
            return;
        }
        stop();
        rec = SpeechRecognizer.createSpeechRecognizer(a);
        rec.setRecognitionListener(new Listener() {
            public void onReadyForSpeech(Bundle b) { setStatus("Te escucho…"); if (said != null) said.setText(""); }
            public void onError(int e) {
                setStatus(e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    ? "No te escuché. Toca el micrófono." : e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                    ? "Sin internet y sin el español descargado para hablar sin conexión." : "No pude escuchar (" + e + ").");
            }
            public void onResults(Bundle b) {
                ArrayList<String> r = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                if (r == null || r.isEmpty()) { setStatus("No te escuché."); return; }
                if (said != null) said.setText("«" + r.get(0) + "»");
                String out = null;
                for (String t : r) { out = run(a, t); if (out != null) break; }
                if (out == null) setStatus("No entendí. Prueba con una de estas:");
                else setStatus(out);
            }
        });
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-419");
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "es-419");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3);
        i.putExtra("android.speech.extra.PREFER_OFFLINE", true);   // sin datos si el español está descargado
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, a.getPackageName());
        try { rec.startListening(i); } catch (Throwable e) { setStatus("No pude usar el micrófono."); }
    }

    // ───────────────────────── órdenes ─────────────────────────

    private static final Pattern NAV = Pattern.compile("^(?:por favor )?(?:llevame|lleva me|ve|vamos|ir|navega|navegar|guiame|como llego|quiero ir|dirigeme|ruta)(?: (?:a|al|hacia|hasta|para))? (.+)$");
    private static final Pattern OPEN = Pattern.compile("^(?:por favor )?(?:abre|abrir|abreme|inicia|iniciar|lanza|ejecuta|muestrame|entra a|entra en)(?: (?:la|el|los|las))?(?: (?:app|aplicacion))?(?: de)? (.+)$");
    private static final Pattern NUM = Pattern.compile("(\\d{1,3})");

    /** Hace la orden; devuelve lo que se hizo o null si no se entendió. */
    static String run(Main a, String text) {
        String t = norm(text);
        if (t.length() == 0) return null;
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);

        // volumen
        if (t.contains("volumen") || t.startsWith("silencio") || t.equals("silencia") || t.contains("quita el sonido")) {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int n = number(t);
            int lv;
            if (t.contains("silencio") || t.contains("silencia") || t.contains("quita el sonido")) lv = 0;
            else if (t.contains("maximo") || t.contains("full")) lv = max;
            else if (t.contains("minimo")) lv = 1;
            else if (t.contains("mitad")) lv = max / 2;
            else if (n >= 0) lv = levelFor(n, max);
            else if (t.contains("sube") || t.contains("subir") || t.contains("aumenta") || t.contains("mas")) lv = cur + Math.max(1, max / 10);
            else if (t.contains("baja") || t.contains("bajar") || t.contains("disminuye") || t.contains("menos")) lv = cur - Math.max(1, max / 10);
            else return null;
            lv = Math.max(0, Math.min(max, lv));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, lv, AudioManager.FLAG_SHOW_UI);
            close();
            return lv == 0 ? "Silencio" : "Volumen en " + shown(lv, max);
        }

        // música
        if (t.matches("^(pausa|pausar|pon pausa|ponle pausa|para la musica|deten la musica|detener la musica|stop|alto)$")) return key(am, KeyEvent.KEYCODE_MEDIA_PAUSE, "Pausa");
        if (t.matches("^(reproduce|reproducir|play|dale play|continua|sigue|pon la musica|pon musica|reanuda|reanudar)$")) return key(am, KeyEvent.KEYCODE_MEDIA_PLAY, "Reproduciendo");
        if (t.matches("^(siguiente|la siguiente|siguiente cancion|proxima|proxima cancion|cambia la cancion|cambia de cancion|otra cancion|adelanta)$")) return key(am, KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente canción");
        if (t.matches("^(anterior|la anterior|cancion anterior|regresa|atras|la de antes)$")) return key(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Canción anterior");

        // tema
        if (t.contains("tema claro") || t.contains("modo claro") || t.contains("modo dia")) { a.maozTheme(true); close(); return "Tema claro"; }
        if (t.contains("tema oscuro") || t.contains("modo oscuro") || t.contains("modo noche")) { a.maozTheme(false); close(); return "Tema oscuro"; }

        // navegación
        if (t.matches("^(cancela|cancelar|termina|terminar|deten|detener|quita|para|finaliza)( la)? (ruta|navegacion|guia)$")) {
            a.maozStopNav(); close(); return "Ruta cancelada";
        }
        String cat = category(t);
        if (cat != null && (t.contains("cerca") || t.contains("mas cercan") || t.split(" ").length <= 2 || NAV.matcher(t).matches())) {
            return navigate(a, null, cat);
        }
        if (t.startsWith("llama") || t.startsWith("marca a") || t.startsWith("marcale")) {
            return "Para llamar, usa Siri desde CarPlay.";
        }
        Matcher m = NAV.matcher(t);
        if (m.matches()) {
            String dest = m.group(1).trim();
            if (dest.matches("^(la |mi )?casa$")) { a.maozFn("nav_home"); close(); return "Llevándote a casa"; }
            if (dest.matches("^(el |mi )?trabajo$|^la oficina$")) { a.maozFn("nav_work"); close(); return "Llevándote al trabajo"; }
            return navigate(a, dest, null);
        }

        // abrir
        m = OPEN.matcher(t);
        String what = m.matches() ? m.group(1).trim() : (t.split(" ").length <= 2 ? t : null);
        if (what != null) {
            String fn = builtin(what);
            if (fn != null) { a.maozFn(fn); close(); return "Abriendo " + pretty(fn); }
            ResolveInfo r = findApp(a, what);
            if (r != null) {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(r.activityInfo.packageName, r.activityInfo.name);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                try { a.startActivity(i); } catch (Throwable e) { return "No pude abrir " + what; }
                close();
                return "Abriendo " + r.loadLabel(a.getPackageManager());
            }
            if (m.matches()) return "No encontré la app «" + what + "»";
        }
        return null;
    }

    private static String navigate(Main a, String query, String cat) {
        setStatus("Buscando en el mapa…");
        a.maozNavigate(query, cat, new Main.MaozDone() {
            public void on(String result) {
                setStatus(result);
                if (result != null && result.startsWith("Guiando")) close();
            }
        });
        return "Buscando en el mapa…";
    }

    private static String category(String t) {
        if (t.matches(".*\\b(gasolinera|gasolineras|gasolina|bomba|combustible|estacion de servicio)\\b.*")) return "fuel";
        if (t.matches(".*\\b(farmacia|farmacias|hospital|clinica|centro de salud)\\b.*")) return "health";
        if (t.matches(".*\\b(parqueadero|parqueo|estacionamiento|parking)\\b.*")) return "parking";
        if (t.matches(".*\\b(restaurante|restaurantes|comida|comer)\\b.*")) return "food";
        return null;
    }

    private static String builtin(String w) {
        if (w.matches("^(car ?play|carplay|apple car ?play|tlink|t link)$")) return "carplay";
        if (w.matches("^(android auto)$")) return "aa";
        if (w.matches("^(camara|camara de reversa|retro|reversa)$")) return "cam";
        if (w.matches("^(bluetooth|blutu|blutooth)$")) return "bt";
        if (w.matches("^(ajustes|configuracion|configuraciones)$")) return "settings";
        if (w.matches("^(archivos|mis archivos|explorador)$")) return "files";
        if (w.matches("^(navegador|internet|chrome|browser)$")) return "web";
        if (w.matches("^(spotify|spoti|espotify)$")) return "spotify";
        if (w.matches("^(apps|aplicaciones|todas las apps|menu)$")) return "apps";
        if (w.matches("^(mapa|el mapa|buscar lugar|buscador)$")) return "nav_search";
        return null;
    }

    private static String pretty(String fn) {
        String[][] n = {{"carplay", "CarPlay"}, {"aa", "Android Auto"}, {"cam", "la cámara"}, {"bt", "Bluetooth"}, {"settings", "Ajustes"},
            {"files", "Archivos"}, {"web", "el navegador"}, {"spotify", "Spotify"}, {"apps", "las apps"}, {"nav_search", "el buscador"}};
        for (String[] x : n) if (x[0].equals(fn)) return x[1];
        return fn;
    }

    private static String key(AudioManager am, int code, String done) {
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        close();
        return done;
    }

    /**
     * Las pantallas del carro suelen tener una barra de volumen de 0 a 30 o 40: si la escala es así de grande, el número
     * dicho es el mismo de la barra. Si la escala es corta (0 a 15), el número se toma como porcentaje.
     */
    static int levelFor(int n, int max) {
        if (max >= 25) return Math.min(n, max);
        return Math.round(Math.min(100, n) * max / 100f);
    }

    private static String shown(int lv, int max) {
        return max >= 25 ? String.valueOf(lv) : Math.round(lv * 100f / max) + " %";
    }

    private static final String[][] WORDS = {
        {"cero", "0"}, {"uno", "1"}, {"dos", "2"}, {"tres", "3"}, {"cuatro", "4"}, {"cinco", "5"}, {"seis", "6"}, {"siete", "7"},
        {"ocho", "8"}, {"nueve", "9"}, {"diez", "10"}, {"once", "11"}, {"doce", "12"}, {"trece", "13"}, {"catorce", "14"},
        {"quince", "15"}, {"dieciseis", "16"}, {"diecisiete", "17"}, {"dieciocho", "18"}, {"diecinueve", "19"}, {"veinte", "20"},
        {"veinticinco", "25"}, {"treinta", "30"}, {"treinta y cinco", "35"}, {"cuarenta", "40"}, {"cincuenta", "50"},
        {"sesenta", "60"}, {"setenta", "70"}, {"ochenta", "80"}, {"noventa", "90"}, {"cien", "100"}};

    static int number(String t) {
        Matcher m = NUM.matcher(t);
        if (m.find()) return Integer.parseInt(m.group(1));
        int best = -1, bestLen = 0;
        for (String[] w : WORDS) {
            if ((" " + t + " ").contains(" " + w[0] + " ") && w[0].length() > bestLen) { best = Integer.parseInt(w[1]); bestLen = w[0].length(); }
        }
        return best;
    }

    static String norm(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static ResolveInfo findApp(Context c, String name) {
        String q = norm(name);
        if (q.length() < 2) return null;
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        ResolveInfo best = null;
        int bestScore = 0;
        for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
            if (c.getPackageName().equals(r.activityInfo.packageName)) continue;
            String l = norm(String.valueOf(r.loadLabel(pm)));
            int sc = l.equals(q) ? 3 : l.startsWith(q) ? 2 : (l.contains(q) || (q.contains(l) && l.length() > 2)) ? 1 : 0;
            if (sc > bestScore) { bestScore = sc; best = r; }
        }
        return best;
    }

    private static Bitmap icon(Context c, String name) {
        try { return android.graphics.BitmapFactory.decodeStream(c.getAssets().open("ic/" + name + ".png")); } catch (Throwable e) { return null; }
    }

    private static GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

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
