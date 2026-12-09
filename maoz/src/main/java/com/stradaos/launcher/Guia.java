package com.stradaos.launcher;

import android.Manifest;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * MAOZ 3.1: la guía paso a paso. Una tarjeta encima del inicio: «Hacerlo» lleva justo al lugar (ajustes, permisos,
 * el emparejamiento…), se hace lo que pide y al volver la tarjeta sigue ahí, con un visto si ya quedó.
 * Se abre sola la primera vez; después, desde Jarvis → Guía o diciendo «abre la guía».
 * Recuerda en qué paso iba aunque la app se cierre.
 */
final class Guia {
    private Guia() { }

    static final int REQ_PERMS = 4320;
    static final String P_STEP = "tour_step", P_DONE = "tour_done", P_OPEN = "tour_open", P_SEEN = "tour_seen";
    private static final Handler ui = new Handler(Looper.getMainLooper());

    private static Main host;
    private static FrameLayout overlay;
    private static LinearLayout content;
    private static TextView kicker, title, body, state, doBtn, nextBtn, backBtn;
    private static Badge badge;
    private static Progress progress;
    private static int step;
    private static List<Step> steps;

    /** Un paso: qué se ve, qué hace «Hacerlo» y cómo saber si ya quedó (null = no se puede saber). */
    private abstract static class Step {
        final String icon, title, body, action;
        Step(String icon, String title, String body, String action) { this.icon = icon; this.title = title; this.body = body; this.action = action; }
        void run(Main a) { }
        Boolean ok(Main a) { return null; }
        String text(Main a) { return body; }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("launcher", 0); }

    // ───────────────────────── ciclo de vida (lo llama Main) ─────────────────────────

    static void resume(final Main a) {
        host = a;
        final SharedPreferences p = prefs(a);
        if (isOpen()) { refresh(a); return; }
        boolean first = !p.getBoolean(P_SEEN, false) && !p.getBoolean(P_DONE, false);
        if (first || p.getBoolean(P_OPEN, false)) {
            ui.postDelayed(new Runnable() { public void run() {
                if (host != a || isOpen() || a.isFinishing()) return;
                open(a, -1);
            } }, first ? 1800 : 300);
        }
    }

    static boolean isOpen() { return overlay != null && overlay.getParent() != null; }

    /** step &lt; 0: donde se quedó. */
    static void open(final Main a, int at) {
        host = a;
        if (Jarvis.isOpen()) Jarvis.close();
        steps = build();
        SharedPreferences p = prefs(a);
        step = at >= 0 ? at : Math.max(0, Math.min(steps.size() - 1, p.getInt(P_STEP, 0)));
        boolean greet = !p.getBoolean(P_SEEN, false);
        p.edit().putBoolean(P_OPEN, true).putBoolean(P_SEEN, true).apply();
        if (isOpen()) { show(a, 0); return; }

        final float s = a.getResources().getDisplayMetrics().density;
        ViewGroup root = (ViewGroup) a.findViewById(android.R.id.content);
        overlay = new FrameLayout(a);
        overlay.setBackgroundColor(Main.LIGHT ? 0xCCEDE7FA : 0xD90A0614);
        overlay.setClickable(true);   // lo de abajo no recibe toques

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            Main.LIGHT ? new int[]{0xFAFFFFFF, 0xF2F3EEFF} : new int[]{0xF22A1F47, 0xF2130D24});
        cg.setCornerRadius(28 * s);
        cg.setStroke(Math.max(1, (int) s), Main.LIGHT ? 0x22000000 : 0x40B9A4FF);
        card.setBackground(cg);
        card.setClickable(true);
        if (Build.VERSION.SDK_INT >= 21) card.setElevation(18 * s);

        // arriba: progreso y «Salir»
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding((int) (26 * s), (int) (18 * s), (int) (16 * s), 0);
        progress = new Progress(a);
        top.addView(progress, new LinearLayout.LayoutParams(0, (int) (8 * s), 1));
        TextView exit = Jarvis.text(a, "Salir", 15, Main.MUTED, true);
        exit.setPadding((int) (18 * s), (int) (8 * s), (int) (10 * s), (int) (8 * s));
        exit.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { close(true); } });
        top.addView(exit);
        card.addView(top);

        // centro: insignia a la izquierda, texto a la derecha
        LinearLayout mid = new LinearLayout(a);
        mid.setGravity(Gravity.CENTER_VERTICAL);
        mid.setPadding((int) (26 * s), (int) (10 * s), (int) (30 * s), 0);
        badge = new Badge(a);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams((int) (150 * s), (int) (150 * s));
        bl.rightMargin = (int) (26 * s);
        mid.addView(badge, bl);
        content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        kicker = Jarvis.text(a, "", 12, Main.LIGHT ? 0xFF6A4FC4 : 0xFFB9A4FF, true);
        kicker.setLetterSpacing(0.2f);
        content.addView(kicker);
        title = Jarvis.text(a, "", 26, Main.TEXT, true);
        title.setPadding(0, (int) (4 * s), 0, 0);
        content.addView(title);
        body = Jarvis.text(a, "", 16, Main.SOFT, false);
        body.setLineSpacing(0, 1.18f);
        body.setPadding(0, (int) (8 * s), 0, 0);
        content.addView(body);
        state = Jarvis.text(a, "", 15, Main.MUTED, true);
        state.setPadding(0, (int) (10 * s), 0, 0);
        content.addView(state);
        mid.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));

        // abajo: Atrás · Hacerlo · Siguiente
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding((int) (20 * s), (int) (6 * s), (int) (20 * s), (int) (20 * s));
        backBtn = Jarvis.pill(a, s, "‹  Atrás", false, new Runnable() { public void run() { go(a, -1); } });
        row.addView(backBtn);
        View gap = new View(a);
        row.addView(gap, new LinearLayout.LayoutParams(0, 1, 1));
        doBtn = Jarvis.pill(a, s, "Hacerlo", true, new Runnable() { public void run() { act(a); } });
        row.addView(doBtn);
        nextBtn = Jarvis.pill(a, s, "Siguiente  ›", false, new Runnable() { public void run() { go(a, +1); } });
        row.addView(nextBtn);
        card.addView(row);

        int sw = a.getResources().getDisplayMetrics().widthPixels, sh = a.getResources().getDisplayMetrics().heightPixels;
        int cw = Math.min(sw - (int) (40 * s), (int) (860 * s));
        int ch = Math.min(sh - (int) (30 * s), (int) (440 * s));
        overlay.addView(card, new FrameLayout.LayoutParams(cw, ch, Gravity.CENTER));
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        overlay.setAlpha(0f);
        overlay.animate().alpha(1f).setDuration(220).start();
        card.setScaleX(0.92f); card.setScaleY(0.92f);
        card.animate().scaleX(1f).scaleY(1f).setDuration(320).setInterpolator(new android.view.animation.OvershootInterpolator(1.2f)).start();
        show(a, 0);
        ui.removeCallbacks(tick);
        ui.postDelayed(tick, 1500);
        if (greet || step == 0) Jarvis.say(a, "Hola " + Jarvis.name(a) + ", bienvenido a MAOZ. Te ayudo a configurar todo, paso a paso.");
    }

    /** Cerrar: con «Salir» se recuerda el paso para seguir después. */
    static void close(boolean byUser) {
        ui.removeCallbacks(tick);
        Main a = host;
        if (a != null) prefs(a).edit().putBoolean(P_OPEN, false).putInt(P_STEP, step).apply();
        final FrameLayout o = overlay;
        overlay = null;
        if (o != null && o.getParent() != null) {
            o.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() { public void run() {
                if (o.getParent() != null) ((ViewGroup) o.getParent()).removeView(o);
            } }).start();
        }
        content = null; badge = null; progress = null; kicker = title = body = state = doBtn = nextBtn = backBtn = null;
        if (byUser && a != null && !prefs(a).getBoolean(P_DONE, false))
            a.maozToast("La guía sigue en Jarvis → Guía, en el paso " + (step + 1));
    }

    /** Al volver de los ajustes, de un permiso o de un diálogo: actualiza el visto. */
    static void refresh(Main a) {
        if (!isOpen() || steps == null) return;
        paintState(a);
    }

    private static final Runnable tick = new Runnable() { public void run() {
        Main a = host;
        if (a == null || !isOpen()) return;
        paintState(a);
        ui.postDelayed(this, 1500);
    } };

    private static void go(final Main a, int d) {
        int to = step + d;
        if (to < 0) return;
        if (to >= steps.size()) { finish(a); return; }
        step = to;
        prefs(a).edit().putInt(P_STEP, step).apply();
        show(a, d);
    }

    private static void finish(Main a) {
        prefs(a).edit().putBoolean(P_DONE, true).putInt(P_STEP, 0).apply();
        close(false);
        Jarvis.say(a, "Todo listo, " + Jarvis.name(a) + ". Cuando quieras, di: hola Jarvis. Buen viaje.");
    }

    private static void act(Main a) {
        Step st = steps.get(step);
        if (st.action == null) { go(a, +1); return; }
        try { st.run(a); } catch (Throwable e) { a.maozToast("No se pudo abrir en esta pantalla"); }
    }

    private static void show(final Main a, int dir) {
        final Step st = steps.get(step);
        final float s = a.getResources().getDisplayMetrics().density;
        Runnable fill = new Runnable() { public void run() {
            if (!isOpen()) return;
            int n = steps.size();
            kicker.setText(step == 0 ? "GUÍA MAOZ" : step == n - 1 ? "¡TERMINASTE!" : "PASO " + step + " DE " + (n - 2));
            title.setText(st.title.replace("{n}", Jarvis.name(a)));
            body.setText(st.text(a).replace("{n}", Jarvis.name(a)));
            badge.set(st.icon, step);
            progress.set(step / (float) (n - 1));
            backBtn.setVisibility(step == 0 ? View.INVISIBLE : View.VISIBLE);
            doBtn.setText(step == 0 ? "Empezar" : step == n - 1 ? "Terminar" : st.action != null ? st.action : "Siguiente  ›");
            nextBtn.setText(step == n - 1 ? "" : "Siguiente  ›");
            nextBtn.setVisibility(step == 0 || step == n - 1 || st.action == null ? View.GONE : View.VISIBLE);
            paintState(a);
        } };
        if (dir == 0) { fill.run(); return; }
        final float off = 40 * s * dir;
        content.animate().alpha(0f).translationX(-off).setDuration(140).withEndAction(new Runnable() { public void run() {
            if (!isOpen()) return;
            fill_run(fill);
            content.setTranslationX(off);
            content.animate().alpha(1f).translationX(0).setDuration(200).start();
        } }).start();
        badge.animate().scaleX(0.85f).scaleY(0.85f).setDuration(140).withEndAction(new Runnable() { public void run() {
            if (badge != null) badge.animate().scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        } }).start();
    }

    private static void fill_run(Runnable r) { r.run(); }

    private static void paintState(Main a) {
        if (state == null) return;
        Step st = steps.get(step);
        Boolean ok = null;
        try { ok = st.ok(a); } catch (Throwable ignored) { }
        if (ok == null) {
            state.setVisibility(View.GONE);
            badge.setOk(false);
            return;
        }
        state.setVisibility(View.VISIBLE);
        badge.setOk(ok);
        if (ok) {
            state.setText("✓  Listo. Toca «Siguiente».");
            state.setTextColor(0xFF3FCB7E);
            nextBtnPrimary(a, true);
        } else {
            state.setText("•  Falta este paso");
            state.setTextColor(Main.LIGHT ? 0xFFB7791F : 0xFFFFB13B);
            nextBtnPrimary(a, false);
        }
    }

    /** Cuando el paso ya quedó, «Siguiente» se pinta morado para invitar a seguir. */
    private static void nextBtnPrimary(Main a, boolean on) {
        if (nextBtn == null || doBtn == null) return;
        float s = a.getResources().getDisplayMetrics().density;
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(24 * s);
        g.setColor(on ? Maoz.PURPLE : (Main.LIGHT ? 0x1A000000 : 0x1FFFFFFF));
        if (!on) g.setStroke(Math.max(1, (int) s), Main.LIGHT ? 0x22000000 : 0x33FFFFFF);
        nextBtn.setBackground(g);
        nextBtn.setTextColor(on ? Color.WHITE : Main.TEXT);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(24 * s);
        d.setColor(on ? (Main.LIGHT ? 0x1A000000 : 0x1FFFFFFF) : Maoz.PURPLE);
        if (on) d.setStroke(Math.max(1, (int) s), Main.LIGHT ? 0x22000000 : 0x33FFFFFF);
        doBtn.setBackground(d);
        doBtn.setTextColor(on ? Main.TEXT : Color.WHITE);
    }

    // ───────────────────────── los pasos ─────────────────────────

    private static boolean granted(Context c, String perm) {
        return Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean start(Main a, Intent... options) {
        for (Intent i : options) {
            try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; } catch (Throwable ignored) { }
        }
        return false;
    }

    private static List<Step> build() {
        List<Step> l = new ArrayList<Step>();
        l.add(new Step("star", "¡Hola, {n}! Bienvenido a MAOZ",
            "Te acompaño a dejar todo listo en unos minutos. En cada paso toca el botón morado: te llevo justo al lugar, "
            + "haces lo que te pido y vuelves aquí. Si algo ya lo tienes, toca «Siguiente». Puedes salir cuando quieras y seguir después.",
            null) { });
        l.add(new Step("favorite", "¿Cómo te llamo?",
            "", "Cambiar nombre") {
            String text(Main a) { return "Así te saluda la pantalla y así te habla Jarvis. Ahora te llamo «" + Jarvis.name(a) + "»."; }
            void run(final Main a) {
                float s = a.getResources().getDisplayMetrics().density;
                final EditText e = new EditText(a);
                e.setText(Jarvis.name(a));
                e.setSelectAllOnFocus(true);
                e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                FrameLayout f = new FrameLayout(a);
                f.setPadding((int) (22 * s), (int) (8 * s), (int) (22 * s), 0);
                f.addView(e);
                new AlertDialog.Builder(a, Main.dlg()).setTitle("Tu nombre").setView(f)
                    .setPositiveButton("Guardar", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) {
                        String n = e.getText().toString().trim();
                        if (n.length() > 0) { prefs(a).edit().putString("user_name", n).apply(); a.maozRebuild(); show(a, 0); }
                    } }).setNegativeButton("Cancelar", null).show();
            }
            Boolean ok(Main a) { return prefs(a).getString("user_name", "").trim().length() > 0; }
        });
        l.add(new Step("apps", "MAOZ como pantalla de inicio",
            "Así, al encender el carro o al tocar la casita, aparece MAOZ y no el menú de fábrica. "
            + "Toca «Fijar», elige MAOZ y luego «Siempre».", "Fijar") {
            void run(Main a) { a.maozMakeHome(); }
            Boolean ok(Main a) { return a.maozIsHome(); }
        });
        l.add(new Step("verified_user", "Permisos",
            "MAOZ necesita tu ubicación (mapa y kilometraje), el micrófono (Jarvis) y la memoria (mapas y fotos). "
            + "Toca «Dar permisos» y responde «Permitir» a cada uno. Nada sale de la pantalla.", "Dar permisos") {
            void run(Main a) {
                if (Build.VERSION.SDK_INT < 23) return;
                a.requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERMS);
            }
            Boolean ok(Main a) {
                return granted(a, Manifest.permission.ACCESS_FINE_LOCATION) && granted(a, Manifest.permission.RECORD_AUDIO)
                    && granted(a, Manifest.permission.READ_EXTERNAL_STORAGE);
            }
        });
        l.add(new Step("music_note", "Ver la canción que suena",
            "Para mostrar la canción, el artista y la carátula de Spotify, activa MAOZ en «Acceso a notificaciones». "
            + "Toca «Abrir», busca MAOZ en la lista, actívalo y vuelve con la flecha de atrás.", "Abrir") {
            void run(Main a) {
                if (!start(a, new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))) a.maozAskNotif();
            }
            Boolean ok(Main a) { return Modern.notificationAccess(a); }
        });
        l.add(new Step("bluetooth", "Tu iPhone por Bluetooth",
            "1. En el iPhone: Ajustes → Bluetooth, actívalo.\n2. Aquí toca «Emparejar», busca tu iPhone y tócalo.\n"
            + "3. Acepta el mismo código en los dos y en el iPhone permite «Sincronizar contactos». Así suena la música y las llamadas.", "Emparejar") {
            void run(Main a) { a.maozFn("bt"); }
            Boolean ok(Main a) {
                BluetoothAdapter b = BluetoothAdapter.getDefaultAdapter();
                return b != null && b.isEnabled() && b.getBondedDevices() != null && !b.getBondedDevices().isEmpty();
            }
        });
        l.add(new Step("wifi", "La pantalla en el internet del iPhone",
            "Sirve para recibir ubicaciones de WhatsApp y tus fotos (casi no gasta datos).\n"
            + "1. En el iPhone: Ajustes → Punto de acceso personal → activa «Permitir a otros conectarse» y «Maximizar compatibilidad».\n"
            + "2. Aquí toca «Abrir WiFi» y conéctate a la red de tu iPhone con su contraseña.", "Abrir WiFi") {
            void run(Main a) { start(a, new Intent(Settings.ACTION_WIFI_SETTINGS), new Intent(Settings.ACTION_SETTINGS)); }
            Boolean ok(Main a) { return PhoneDrop.localIp(a) != null; }
        });
        l.add(new Step("phone_iphone", "CarPlay con T-Link",
            "1. Toca «Abrir CarPlay» (abre la app T-Link de la pantalla).\n"
            + "2. Con el iPhone conectado por Bluetooth (o por cable USB), CarPlay aparece solo.\n"
            + "3. La primera vez, en el iPhone toca «Usar CarPlay». Para volver a MAOZ, toca la casita.", "Abrir CarPlay") {
            void run(Main a) { a.maozFn("carplay"); }
        });
        l.add(new Step("map", "El mapa sin internet",
            "El mapa de Guayas, Santa Elena y Manabí ya viene dentro de MAOZ: busca lugares y te guía sin gastar datos. "
            + "Toca «Probar» y escribe, por ejemplo, Mall del Sol.", "Probar") {
            void run(Main a) {
                step++;   // al volver, la guía sigue en el paso siguiente
                close(false);
                a.maozToast("Cuando termines, di «abre la guía» o toca Jarvis → Guía para seguir");
                a.maozFn("nav_search");
            }
            Boolean ok(Main a) { return LiveMapView.fileMap != null; }
        });
        l.add(new Step("speed", "El kilometraje del tablero",
            "Escribe los kilómetros que marca el tablero del Sail. Desde ahí MAOZ los va sumando solo con el GPS, "
            + "y te avisa del cambio de aceite.", "Escribir km") {
            void run(final Main a) { a.maozAskOdo(new Runnable() { public void run() { refresh(a); } }); }
            Boolean ok(Main a) { return prefs(a).contains("odo_base_km"); }
        });
        l.add(new Step("mic", "La voz sin internet",
            "Para que Jarvis te entienda sin gastar datos, descarga el español una sola vez (unos 40 MB, mejor con WiFi): "
            + "toca «Abrir», entra a «Reconocimiento de voz sin conexión» → Todos → Español (Latinoamérica) → Descargar. "
            + "Si no aparece, Jarvis igual funciona con los datos del iPhone (muy poquito).", "Abrir") {
            void run(Main a) {
                Intent g = new Intent();
                g.setComponent(new ComponentName("com.google.android.googlequicksearchbox", "com.google.android.voicesearch.greco3.languagepack.InstallActivity"));
                start(a, g, new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), new Intent("android.settings.VOICE_INPUT_SETTINGS"),
                    new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS));
            }
        });
        l.add(new Step("jarvis", "«Hola Jarvis»",
            "Jarvis aprende tu voz: apaga la música y di «Hola Jarvis» tres veces cuando te lo pida. "
            + "Después, con solo decirlo, se abre y te responde. Prueba: «pon la ubicación Mall del Sol».", "Enseñar mi voz") {
            void run(Main a) { Jarvis.enroll(a); }
            Boolean ok(Main a) { return WakeWord.enrolled(a) && prefs(a).getBoolean(Jarvis.P_WAKE, false); }
        });
        l.add(new Step("equalizer", "Tu sonido",
            "Elige el estilo que más escuchas (reggaetón, trap, pop, bachata…) y ajusta bajo, voz e instrumentos. "
            + "Deja activado «Proteger parlantes» para que las puertas no vibren.", "Elegir sonido") {
            void run(Main a) { AudioFx.open(a); }
            Boolean ok(Main a) { return prefs(a).contains("fx_style"); }
        });
        l.add(new Step("add_photo_alternate", "Fotos con tu esposa",
            "En lugar del carro pueden ir pasando sus fotos. Toca «Pasar fotos», escanea el código con la cámara del iPhone, "
            + "elige las fotos de tu galería y envíalas. Para cambiar entre fotos y carro, mantén presionada la tarjeta.", "Pasar fotos") {
            void run(Main a) { PhoneDrop.openFotos(a); }
            Boolean ok(Main a) { return Fotos.count(a) > 0; }
        });
        l.add(new Step("fact_check", "¡Todo listo, {n}!",
            "• Di «Hola Jarvis» y pide lo que necesites: «llévame a casa», «volumen a 20», «modo reggaetón».\n"
            + "• Mantén presionada la tarjeta del carro para ver tus fotos o el carro.\n"
            + "• Esta guía siempre está en Jarvis → Guía, o di «abre la guía».",
            null) { });
        return l;
    }

    // ───────────────────────── dibujos ─────────────────────────

    /** Barra de progreso morada que avanza con animación. */
    static final class Progress extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float v, shown;
        Progress(Context c) { super(c); }
        void set(float to) { v = to; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            shown += (v - shown) * 0.2f;
            if (Math.abs(v - shown) > 0.002f) postInvalidateOnAnimation(); else shown = v;
            p.setColor(Main.LIGHT ? 0x1A000000 : 0x26FFFFFF);
            c.drawRoundRect(new RectF(0, 0, w, h), h / 2, h / 2, p);
            p.setColor(Maoz.PURPLE);
            c.drawRoundRect(new RectF(0, 0, Math.max(h, w * shown), h), h / 2, h / 2, p);
        }
    }

    /** Círculo con el ícono del paso (o el número) y un visto verde cuando ya quedó. */
    static final class Badge extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private android.graphics.Bitmap ic;
        private int num;
        private boolean ok;
        private long t0 = android.os.SystemClock.uptimeMillis();
        Badge(Context c) { super(c); }
        void set(String icon, int n) {
            num = n;
            ic = null;
            try {
                java.io.InputStream in = getContext().getAssets().open("ic/" + icon + ".png");
                ic = android.graphics.BitmapFactory.decodeStream(in);
                in.close();
            } catch (Throwable ignored) { }
            invalidate();
        }
        void setOk(boolean o) { if (o != ok) { ok = o; invalidate(); } }
        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), cx = w / 2, cy = h / 2, r = Math.min(w, h) / 2 - 6;
            float t = (android.os.SystemClock.uptimeMillis() - t0) / 1000f;
            float pulse = (float) (0.5 + 0.5 * Math.sin(t * 2.2));
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.RadialGradient(cx, cy, r * 1.05f, new int[]{0x668E5CF7, 0x008E5CF7}, null, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * (0.98f + 0.04f * pulse), p);
            p.setShader(new android.graphics.LinearGradient(0, 0, w, h, 0xFFA77BFF, 0xFF6236D6, android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * 0.78f, p);
            p.setShader(null);
            if (ic != null) {
                float sz = r * 0.8f;
                p.setColorFilter(new android.graphics.PorterDuffColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN));
                c.drawBitmap(ic, null, new RectF(cx - sz / 2, cy - sz / 2, cx + sz / 2, cy + sz / 2), p);
                p.setColorFilter(null);
            } else {
                p.setColor(Color.WHITE);
                p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(r * 0.7f);
                c.drawText(String.valueOf(num), cx, cy + r * 0.25f, p);
            }
            if (ok) {
                float br = r * 0.26f, bx = cx + r * 0.58f, by = cy + r * 0.58f;
                p.setColor(0xFF3FCB7E);
                c.drawCircle(bx, by, br, p);
                p.setColor(Color.WHITE);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(br * 0.28f);
                p.setStrokeCap(Paint.Cap.ROUND);
                android.graphics.Path ck = new android.graphics.Path();
                ck.moveTo(bx - br * 0.45f, by + br * 0.02f);
                ck.lineTo(bx - br * 0.1f, by + br * 0.38f);
                ck.lineTo(bx + br * 0.5f, by - br * 0.35f);
                c.drawPath(ck, p);
                p.setStyle(Paint.Style.FILL);
            }
            if (isShown()) postInvalidateDelayed(50);
        }
    }
}
