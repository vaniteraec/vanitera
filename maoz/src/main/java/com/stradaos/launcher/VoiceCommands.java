package com.stradaos.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.text.Normalizer;
import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * MAOZ: las órdenes que entiende Jarvis. Sin inteligencia artificial: el texto reconocido se compara con frases
 * fijas. run() hace la orden y le pasa a Jarvis lo que debe responder (Jarvis.done) o devuelve null si no entendió.
 */
final class VoiceCommands {
    private VoiceCommands() { }

    static final String HELP =
        "• «Llévame a Mall del Sol», «pon la ubicación Urbanización La Joya», «llévame a casa»\n"
        + "• «Gasolinera más cercana», «farmacia cercana», «parqueadero», «cancela la ruta»\n"
        + "• «Volumen a 20», «sube el volumen a 40», «baja el volumen», «silencio»\n"
        + "• «Pausa», «reproduce», «siguiente», «anterior», «abre Spotify»\n"
        + "• «Modo reggaetón / trap / pop / bachata», «sube el bajo», «más voz», «abre el ecualizador»\n"
        + "• «¿A qué velocidad voy?», «¿cuánto he recorrido hoy?», «¿qué hora es?»\n"
        + "• «Abre la cámara», «abre Bluetooth», «abre Waze», «tema claro», «tema oscuro»\n"
        + "• «¿Cuánto falta?», «pantalla completa», «recomiéndame», «farmacia cercana», «hospital cercano»\n"
        + "• «Avísame a 100», «apaga la alerta de velocidad»\n"
        + "• «Recibir ubicación» (la que te mandaron por WhatsApp)";

    private static final String NAV_VERBS = "llevame|lleva me|ve|vamos|ir|navega|navegar|guiame|como llego|quiero ir|dirigeme|"
        + "pon la ruta|ponme la ruta|traza la ruta|ruta|busca|buscame|donde queda|encuentra";
    private static final Pattern NAV = Pattern.compile("^(?:por favor |jarvis )?(?:" + NAV_VERBS + ")(?: (?:a|al|hacia|hasta|para|en))?(?: la| el)? (.+)$");
    private static final Pattern LOC = Pattern.compile("^(?:(?:por favor|jarvis) )?(?:(?:pon|ponme|coloca|marca|ve|vamos)(?: en| a)? )?(?:(?:la|el|mi) )?(?:ubicacion|direccion|destino|gps)(?: (?:de|a|en|hacia))?(?: (?:la|el))? (.+)$");
    private static final Pattern OPEN = Pattern.compile("^(?:por favor |jarvis )?(?:abre|abrir|abreme|inicia|iniciar|lanza|ejecuta|muestrame|entra a|entra en|pon|ponme)(?: (?:la|el|los|las))?(?: (?:app|aplicacion))?(?: de)? (.+)$");
    private static final Pattern NUM = Pattern.compile("(\\d{1,3})");

    /** Hace la orden; devuelve lo que respondió Jarvis o null si no se entendió. */
    static String run(Main a, String text) {
        String t = polite(norm(text));
        // 3.3: los números dichos en palabras («ciento diez») como cifras, para el volumen y la alerta de velocidad
        String tn = numerals(t);
        if (t.length() == 0) return reply(a, "Dime, " + Jarvis.name(a) + ".", false);
        String n = Jarvis.name(a);
        AudioManager am = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);

        // charla corta
        if (t.matches("^(gracias|muchas gracias|gracias jarvis)$")) return reply(a, "Para servirte, " + n + ".", true);
        if (t.matches("^(nada|olvidalo|cancela|cancelar|no|adios|chao|cierra|cerrar|salir)$")) return reply(a, "Entendido.", true);
        if (t.matches("^(como estas|que tal|todo bien)$")) return reply(a, "Todos los sistemas en orden, " + n + ". ¿A dónde vamos?", false);

        // volumen
        if (t.matches("^(mas alto|subele|subele un poco|sube un poco|mas fuerte)$")) t = "sube el volumen";
        if (t.matches("^(mas bajo|bajale|bajale un poco|baja un poco|mas suave|mas despacio)$")) t = "baja el volumen";
        if (t.contains("volumen") || t.startsWith("silencio") || t.equals("silencia") || t.contains("quita el sonido")) {
            if (t.contains("extra")) return eqOpen(a);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC), cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            int num = number(tn);
            int lv;
            if (t.contains("silencio") || t.contains("silencia") || t.contains("quita el sonido")) lv = 0;
            else if (t.contains("maximo") || t.contains("full")) lv = max;
            else if (t.contains("minimo")) lv = 1;
            else if (t.contains("mitad")) lv = max / 2;
            else if (num >= 0) lv = levelFor(num, max);
            else if (t.contains("sube") || t.contains("subir") || t.contains("aumenta") || t.contains("mas")) lv = cur + Math.max(1, max / 10);
            else if (t.contains("baja") || t.contains("bajar") || t.contains("disminuye") || t.contains("menos")) lv = cur - Math.max(1, max / 10);
            else return null;
            lv = Math.max(0, Math.min(max, lv));
            am.setStreamVolume(AudioManager.STREAM_MUSIC, lv, AudioManager.FLAG_SHOW_UI);
            return reply(a, lv == 0 ? "Silencio." : "Volumen en " + shown(lv, max) + ".", true);
        }

        // música
        if (t.matches("^(pausa|pausar|pon pausa|ponle pausa|para la musica|deten la musica|detener la musica|stop|alto|pausa la musica)$")) return key(a, am, KeyEvent.KEYCODE_MEDIA_PAUSE, "Pausa.");
        if (t.matches("^(reproduce|reproducir|play|dale play|continua|sigue|pon la musica|pon musica|reanuda|reanudar|quita la pausa)$")) return key(a, am, KeyEvent.KEYCODE_MEDIA_PLAY, "Reproduciendo.");
        if (t.matches("^(siguiente|la siguiente|siguiente cancion|proxima|proxima cancion|cambia la cancion|cambia de cancion|otra cancion|adelanta|pasa la cancion)$")) return key(a, am, KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente canción.");
        if (t.matches("^(anterior|la anterior|cancion anterior|regresa|atras|la de antes|regresa la cancion)$")) return key(a, am, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Canción anterior.");

        // ecualizador
        Matcher em = Pattern.compile("^(?:pon |ponme |activa )?(?:el )?(?:modo|estilo|ecualizador|ecualizacion|sonido)(?: en| de| para)? (reggaeton|regueton|reguetón|trap|pop|bachata|normal|voz clara|voz|plano)$").matcher(t);
        if (em.matches()) {
            String st = em.group(1).replace("regueton", "reggaeton").replace("plano", "normal");
            String set = AudioFx.setStyle(a, st);
            return set != null ? reply(a, "Sonido en modo " + set + ".", true) : null;
        }
        if (t.matches("^(abre |abrir |muestrame )?(el )?(ecualizador|sonido|ajustes de sonido)$")) return eqOpen(a);
        if (t.matches(".*\\b(sube|subele|mas|aumenta)( el| los)? (bajo|bajos|graves)\\b.*")) return reply(a, "Bajo en " + signed(AudioFx.nudge(a, AudioFx.P_BASS, 1)) + ".", true);
        if (t.matches(".*\\b(baja|bajale|menos|quita|disminuye)( el| los)? (bajo|bajos|graves)\\b.*")) return reply(a, "Bajo en " + signed(AudioFx.nudge(a, AudioFx.P_BASS, -1)) + ".", true);
        if (t.matches(".*\\b(sube|subele|mas|aumenta)( la)? (voz|voces)\\b.*")) return reply(a, "Voz en " + signed(AudioFx.nudge(a, AudioFx.P_VOICE, 1)) + ".", true);
        if (t.matches(".*\\b(baja|bajale|menos|disminuye)( la)? (voz|voces)\\b.*")) return reply(a, "Voz en " + signed(AudioFx.nudge(a, AudioFx.P_VOICE, -1)) + ".", true);
        if (t.matches(".*\\b(sube|mas|aumenta)( los)? (instrumentos|agudos|brillo)\\b.*")) return reply(a, "Instrumentos en " + signed(AudioFx.nudge(a, AudioFx.P_TREBLE, 1)) + ".", true);
        if (t.matches(".*\\b(baja|menos|disminuye)( los)? (instrumentos|agudos|brillo)\\b.*")) return reply(a, "Instrumentos en " + signed(AudioFx.nudge(a, AudioFx.P_TREBLE, -1)) + ".", true);

        // datos del viaje
        if (t.matches(".*\\b(que hora es|la hora|dime la hora)\\b.*")) {
            Calendar c = Calendar.getInstance();
            int h = c.get(Calendar.HOUR), m = c.get(Calendar.MINUTE);
            if (h == 0) h = 12;
            return reply(a, "Son las " + h + (m > 0 ? " y " + m : "") + (c.get(Calendar.AM_PM) == Calendar.AM ? " de la mañana." : c.get(Calendar.HOUR_OF_DAY) < 19 ? " de la tarde." : " de la noche."), false);
        }
        Matcher sa = Pattern.compile("^(avisame|avisa|alerta)( de velocidad)? (a|en) (\\d{2,3})( km| kilometros| por hora)*$").matcher(tn);
        int sv = sa.matches() ? Integer.parseInt(sa.group(4)) : -1;
        // 3.3: más formas: «avísame cuando pase de 100», «pon la alerta en 90», «límite de velocidad 100»
        if (sv < 0 && tn.matches(".*\\b(avisame|avisa|alerta|aviso|limite)\\b.*") && !tn.matches(".*\\b(apaga|quita|desactiva)\\b.*")) {
            Matcher dm = Pattern.compile("\\b(\\d{2,3})\\b").matcher(tn);
            if (dm.find() && (tn.contains("velocidad") || tn.contains("km") || tn.contains("kilometro") || tn.contains("pase") || tn.contains("alerta"))) sv = Integer.parseInt(dm.group(1));
        }
        if (sv >= 30 && sv <= 200) {
            a.getSharedPreferences("launcher", 0).edit().putInt("speed_alert", sv).apply();
            return reply(a, "Te aviso al pasar " + sv + " kilómetros por hora.", true);
        }
        if (t.matches("^(apaga|quita|desactiva|cancela) (la |el )?(alerta|aviso) de velocidad$")) {
            a.getSharedPreferences("launcher", 0).edit().putInt("speed_alert", 0).apply();
            return reply(a, "Alerta de velocidad apagada.", true);
        }

        if (t.matches(".*\\b(velocidad|que tan rapido|a cuanto voy)\\b.*")) {
            float v = a.maozSpeedKmh();
            return reply(a, Float.isNaN(v) ? "Todavía no tengo señal de GPS." : v < 2 ? "Estamos detenidos." : "Vamos a " + Math.round(v) + " kilómetros por hora.", false);
        }
        if (t.matches(".*\\b(recorrido|kilometros|cuanto he manejado|cuanto llevo)\\b.*")) {
            float km = Maoz.tripKm(a);
            return reply(a, "Hoy llevas " + String.format(Locale.US, km < 10 ? "%.1f" : "%.0f", km).replace('.', ',') + " kilómetros.", false);
        }

        // 3.3: guía
        if (t.matches(".*\\b(cuanto falta|cuanto me falta|a que hora llego|cuando llego|tiempo de llegada|cuanto tiempo falta)\\b.*")) {
            if (Nav.active == null) return reply(a, "No tenemos una ruta activa. Dime a dónde vamos.", false);
            int min = (int) Math.max(1, Math.round(Nav.remDurS / 60.0));
            Calendar c = Calendar.getInstance();
            c.add(Calendar.SECOND, (int) Nav.remDurS);
            double km = Nav.remDistM / 1000.0;
            return reply(a, "Llegamos a las " + c.get(Calendar.HOUR_OF_DAY) + ":" + String.format(Locale.US, "%02d", c.get(Calendar.MINUTE))
                + ". Faltan " + (min >= 60 ? (min / 60) + " horas y " + (min % 60) + " minutos" : min + " minutos") + ", "
                + (km < 1 ? Math.round(Nav.remDistM) + " metros." : String.format(Locale.US, km < 10 ? "%.1f" : "%.0f", km).replace('.', ',') + " kilómetros."), false);
        }
        if (t.matches(".*\\b(pantalla completa|mapa grande|agranda el mapa|mapa completo)\\b.*")) {
            Jarvis.close();
            if (Nav.active != null) { NavFull.open(a); return "Pantalla completa."; }
            a.maozFn("nav_search");
            return "Buscador.";
        }
        if (t.matches(".*\\b(recomiendame|recomendaciones|recomendado|a donde voy|sugiereme|sugerencias)\\b.*")) {
            double[] w = a.maozWhere();
            java.util.List<NavPanel.Reco> rc = NavPanel.recommend(a, w[0], w[1], 1);
            Jarvis.close();
            a.maozFn("nav_search");
            return rc.isEmpty() ? "Abriendo el buscador." : "Te recomiendo " + rc.get(0).place.name + ".";
        }

        // tema
        if (t.contains("tema claro") || t.contains("modo claro") || t.contains("modo dia")) { a.maozTheme(true); return reply(a, "Tema claro.", true); }
        if (t.contains("tema oscuro") || t.contains("modo oscuro") || t.contains("modo noche")) { a.maozTheme(false); return reply(a, "Tema oscuro.", true); }

        // ubicaciones
        if (t.matches(".*\\b(recibir|recibe|abre|enviar|mandar|me enviaron|me mandaron)( la)? ubicacion\\b.*") || t.contains("ubicacion de whatsapp")) {
            Jarvis.close();
            PhoneDrop.open(a);
            return "Recibir ubicación";
        }
        if (t.matches("^(cancela|cancelar|termina|terminar|deten|detener|quita|para|finaliza)( la)? (ruta|navegacion|guia)$")) {
            a.maozStopNav();
            return reply(a, "Ruta cancelada.", true);
        }
        String cat = category(t);
        if (cat != null && (t.contains("cerca") || t.contains("mas cercan") || t.split(" ").length <= 2 || NAV.matcher(t).matches())) {
            return navigate(a, null, cat);
        }
        if (t.startsWith("llama") || t.startsWith("marca a") || t.startsWith("marcale")) return reply(a, "Para llamar, usa Siri en tu iPhone.", false);
        Matcher m = LOC.matcher(t);
        if (!m.matches()) m = NAV.matcher(t);
        if (m.matches()) {
            String dest = m.group(1).trim();
            if (dest.matches("^(la |mi )?casa$")) { a.maozFn("nav_home"); return reply(a, "Te llevo a casa, " + n + ".", true); }
            if (dest.matches("^(el |mi )?trabajo$|^la oficina$")) { a.maozFn("nav_work"); return reply(a, "Te llevo al trabajo.", true); }
            return navigate(a, original(text, dest), null);
        }

        if (t.matches("^(abre |abrir |muestra |empieza |inicia )?(la )?(guia|configuracion inicial|ayuda para configurar)( paso a paso)?$") || t.matches("^(ayudame a )?configurar( todo)?$")) {
            Jarvis.close();
            Guia.open(a, -1);
            return "Abriendo la guía.";
        }
        if (t.matches("^(pon|muestra|muestrame|ver|abre) (mis |las |nuestras )?fotos$")) {
            if (Fotos.count(a) == 0) { PhoneDrop.openFotos(a); return reply(a, "Todavía no tienes fotos. Pásalas desde tu iPhone con el código.", false); }
            a.getSharedPreferences("launcher", 0).edit().putString(Fotos.P_MODE, "fotos").apply();
            a.maozRebuild();
            return reply(a, "Listo, ahí están tus fotos.", true);
        }
        if (t.matches("^(pon|muestra|muestrame|ver) (el |mi )?(carro|auto|vehiculo)$")) {
            a.getSharedPreferences("launcher", 0).edit().putString(Fotos.P_MODE, "carro").apply();
            a.maozRebuild();
            return reply(a, "Listo, volvió el carro.", true);
        }

        // abrir
        m = OPEN.matcher(t);
        String what = m.matches() ? m.group(1).trim() : (t.split(" ").length <= 2 ? t : null);
        if (what != null) {
            String fn = builtin(what);
            if ("sonido".equals(fn)) return eqOpen(a);
            if (fn != null) { a.maozFn(fn); return reply(a, "Abriendo " + pretty(fn) + ".", true); }
            ResolveInfo r = findApp(a, what);
            if (r != null) {
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.addCategory(Intent.CATEGORY_LAUNCHER);
                i.setClassName(r.activityInfo.packageName, r.activityInfo.name);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                try { a.startActivity(i); } catch (Throwable e) { return reply(a, "No pude abrir " + what + ".", false); }
                return reply(a, "Abriendo " + r.loadLabel(a.getPackageManager()) + ".", true);
            }
            if (m.matches()) return reply(a, "No encontré la app " + what + ".", false);
        }
        return null;
    }

    private static String reply(Main a, String r, boolean close) {
        if (close) Jarvis.done(a, r);
        else Jarvis.say(a, r);
        return r;
    }

    private static String eqOpen(Main a) {
        Jarvis.close();
        AudioFx.open(a);
        return "Ecualizador";
    }

    private static String signed(int v) { return v == 0 ? "normal" : v > 0 ? "más " + v : "menos " + (-v); }

    /** El destino como se dijo (con mayúsculas y tildes), para buscarlo y para que Jarvis lo nombre bien. */
    private static String original(String said, String normDest) {
        String[] w = said.trim().split("\\s+");
        int k = normDest.split(" ").length;
        if (w.length >= k) {
            StringBuilder b = new StringBuilder();
            for (int i = w.length - k; i < w.length; i++) b.append(i > w.length - k ? " " : "").append(w[i]);
            if (norm(b.toString()).equals(normDest)) return b.toString();
        }
        return normDest;
    }

    private static String navigate(final Main a, final String query, String cat) {
        Jarvis.setStatus("Buscando en el mapa…");
        a.maozNavigate(query, cat, new Main.MaozDone() {
            public void on(String result) {
                if (result != null && result.startsWith("Guiando a ")) {
                    String place = result.substring(10).replaceAll("\\.$", "");
                    int comma = place.indexOf(',');
                    Jarvis.done(a, "Listo, " + Jarvis.name(a) + ". Te llevo a " + (comma > 0 ? place.substring(0, comma) : place) + ".");
                } else Jarvis.say(a, result != null ? result : "No encontré ese lugar.");
            }
        });
        return "Buscando en el mapa…";
    }

    private static String category(String t) {
        if (t.matches(".*\\b(gasolinera|gasolineras|gasolina|bomba|combustible|estacion de servicio)\\b.*")) return "fuel";
        if (t.matches(".*\\b(farmacia|farmacias|botica)\\b.*")) return "pharmacy";
        if (t.matches(".*\\b(hospital|hospitales|clinica|clinicas|centro de salud|consultorio|emergencia)\\b.*")) return "hospital";
        if (t.matches(".*\\b(banco|bancos|cajero|cajeros|cajero automatico)\\b.*")) return "bank";
        if (t.matches(".*\\b(supermercado|supermercados|super|tienda|mall|centro comercial)\\b.*") && t.contains("cerca")) return "market";
        if (t.matches(".*\\b(cafe|cafeteria|cafeterias)\\b.*") && !t.contains("ecualiz")) return "cafe";
        if (t.matches(".*\\b(parqueadero|parqueo|estacionamiento|parking)\\b.*")) return "parking";
        if (t.matches(".*\\b(restaurante|restaurantes|comida|comer)\\b.*")) return "food";
        return null;
    }

    private static String builtin(String w) {
        if (w.matches("^(car ?play|carplay|apple car ?play|tlink|t link)$")) return "carplay";
        if (w.matches("^(android auto)$")) return "aa";
        if (w.matches("^(camara|camara de reversa|retro|reversa)$")) return "cam";
        if (w.matches("^(bluetooth|blutu|blutooth|el bluetooth)$")) return "bt";
        if (w.matches("^(ajustes|configuracion|configuraciones)$")) return "settings";
        if (w.matches("^(archivos|mis archivos|explorador)$")) return "files";
        if (w.matches("^(navegador|internet|chrome|browser)$")) return "web";
        if (w.matches("^(spotify|spoti|espotify|spotify lite)$")) return "spotify";
        if (w.matches("^(apps|aplicaciones|todas las apps|menu)$")) return "apps";
        if (w.matches("^(mapa|el mapa|buscar lugar|buscador)$")) return "nav_search";
        if (w.matches("^(ecualizador|sonido)$")) return "sonido";
        return null;
    }

    private static String pretty(String fn) {
        String[][] n = {{"carplay", "CarPlay"}, {"aa", "Android Auto"}, {"cam", "la cámara"}, {"bt", "Bluetooth"}, {"settings", "Ajustes"},
            {"files", "Archivos"}, {"web", "el navegador"}, {"spotify", "Spotify"}, {"apps", "las apps"}, {"nav_search", "el buscador"}};
        for (String[] x : n) if (x[0].equals(fn)) return x[1];
        return fn;
    }

    private static String key(Main a, AudioManager am, int code, String done) {
        long t = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0));
        return reply(a, done, true);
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
        return max >= 25 ? String.valueOf(lv) : Math.round(lv * 100f / max) + " por ciento";
    }

    private static final String[][] WORDS = {
        {"cero", "0"}, {"uno", "1"}, {"dos", "2"}, {"tres", "3"}, {"cuatro", "4"}, {"cinco", "5"}, {"seis", "6"}, {"siete", "7"},
        {"ocho", "8"}, {"nueve", "9"}, {"diez", "10"}, {"once", "11"}, {"doce", "12"}, {"trece", "13"}, {"catorce", "14"},
        {"quince", "15"}, {"dieciseis", "16"}, {"diecisiete", "17"}, {"dieciocho", "18"}, {"diecinueve", "19"}, {"veinte", "20"},
        {"veinticinco", "25"}, {"treinta", "30"}, {"treinta y cinco", "35"}, {"cuarenta", "40"}, {"cincuenta", "50"},
        {"sesenta", "60"}, {"setenta", "70"}, {"ochenta", "80"}, {"noventa", "90"}, {"cien", "100"}};

    /** Quita lo que no cambia la orden: «oye», «por favor», «jarvis», «puedes…», «quiero que…». */
    static String polite(String t) {
        String o;
        do {
            o = t;
            t = t.replaceFirst("^(oye|hola|hey|ey|por favor|porfa|jarvis|hola jarvis|oye jarvis|puedes|podrias|me puedes|me podrias|quiero que|necesito que|ayudame a) ", "");
            t = t.replaceFirst(" (por favor|porfa|jarvis|gracias)$", "");
        } while (!t.equals(o));
        return t.equals("jarvis") || t.equals("hola jarvis") || t.equals("oye jarvis") ? "" : t;
    }

    private static final String[] UNITS = {"cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve"};
    private static final String[] TEENS = {"diez", "once", "doce", "trece", "catorce", "quince", "dieciseis", "diecisiete", "dieciocho", "diecinueve"};
    private static final String[] TWENTIES = {"veinte", "veintiuno", "veintidos", "veintitres", "veinticuatro", "veinticinco", "veintiseis", "veintisiete", "veintiocho", "veintinueve"};
    private static final String[] TENS = {"", "", "veinte", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa"};

    private static int idx(String[] a, String w) { for (int i = 0; i < a.length; i++) if (a[i].equals(w)) return i; return -1; }

    /** «ciento diez» → 110, «cuarenta y cinco» → 45, «veinte» → 20 (de 0 a 199; «un/una» se dejan: son artículos). */
    static String numerals(String t) {
        String[] w = t.split(" ");
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < w.length) {
            int v = -1, j = i;
            if (w[j].equals("cien") || w[j].equals("ciento")) { v = 100; j++; }
            int rest = -1, k = j;
            if (k < w.length) {
                int x;
                if ((x = idx(TWENTIES, w[k])) >= 0) { rest = 20 + x; k++; }
                else if ((x = idx(TEENS, w[k])) >= 0) { rest = 10 + x; k++; }
                else if ((x = idx(TENS, w[k])) >= 3) {
                    rest = x * 10; k++;
                    int u;
                    if (k + 1 < w.length && w[k].equals("y") && (u = idx(UNITS, w[k + 1])) >= 1) { rest += u; k += 2; }
                } else if ((x = idx(UNITS, w[k])) >= 0) { rest = x; k++; }
            }
            if (v > 0 && rest >= 0 && rest < 100) { v += rest; j = k; }
            else if (v < 0 && rest >= 0) { v = rest; j = k; }
            if (v >= 0) { out.append(out.length() > 0 ? " " : "").append(v); i = j; }
            else { out.append(out.length() > 0 ? " " : "").append(w[i]); i++; }
        }
        return out.toString();
    }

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
}
