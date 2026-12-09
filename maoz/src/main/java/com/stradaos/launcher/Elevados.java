package com.stradaos.launcher;

import android.app.Activity;
import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * MAOZ 3.5: avisos de paso elevado, como en Waze: «sube al paso elevado» o «no subas al paso elevado, sigue por
 * la derecha». Sin internet: se cruzan los puentes del mapa incluido (bridge=yes en vías para carro) con la ruta.
 *
 * - La ruta va ENCIMA de un puente y al lado hay otra vía que sigue igual (la de abajo) → hay que SUBIR.
 * - Un puente va PARALELO a la ruta, a pocos metros, en el mismo sentido, y la ruta sigue por abajo → NO SUBIR.
 * Los puentes sobre ríos sin otra vía al lado no avisan nada (no hay nada que decidir).
 */
final class Elevados {
    private Elevados() { }

    static final class Ev {
        double alongM;      // donde empieza el puente, medido sobre la ruta
        boolean take;       // true = subir; false = seguir por abajo
        int side;           // si no hay que subir: el puente queda a la izquierda (-1) o a la derecha (+1)
        String name;
        int said;           // 1 = aviso de lejos dicho, 2 = aviso de cerca dicho
    }

    /** Cuánto antes del puente empieza la rampa (ahí se decide). */
    static final double RAMP_M = 120;

    private static final class Way {
        boolean bridge; int oneway, rank; String name; double[] ll;
        double minLa, maxLa, minLo, maxLo;
    }

    /** Se llama en segundo plano al activar una ruta. */
    static List<Ev> scan(OfflineMap fm, Nav.Route r) {
        final List<Ev> out = new ArrayList<Ev>();
        if (fm == null || r == null || r.pts == null || r.pts.length < 4 || r.cumDistM == null) return out;
        final List<Way> bridges = new ArrayList<Way>(), roads = new ArrayList<Way>();
        fm.roadsAlong(r.pts, new OfflineMap.RoadSink() {
            public void way(int rank, boolean bridge, int oneway, String name, double[] ll) {
                if (!bridge && rank < 3) return;
                Way w = new Way();
                w.bridge = bridge; w.oneway = oneway; w.rank = rank; w.name = name; w.ll = ll;
                w.minLa = w.maxLa = ll[0]; w.minLo = w.maxLo = ll[1];
                for (int i = 0; i < ll.length; i += 2) {
                    w.minLa = Math.min(w.minLa, ll[i]); w.maxLa = Math.max(w.maxLa, ll[i]);
                    w.minLo = Math.min(w.minLo, ll[i + 1]); w.maxLo = Math.max(w.maxLo, ll[i + 1]);
                }
                if (bridge) bridges.add(w); else roads.add(w);
            }
        });
        if (bridges.isEmpty()) return out;
        int nPts = r.pts.length / 2;
        List<double[]> onSpans = new ArrayList<double[]>();     // tramos donde la ruta va encima de algún puente
        for (Way b : bridges) {
            if (b.oneway == -1) reverse(b);
            int mid = b.ll.length / 4;
            if (closest(r.pts, b.ll[mid * 2], b.ll[mid * 2 + 1], 0, nPts - 2)[0] > 250) continue;   // lejos de la ruta
            double[][] smp = sample(b.ll, 10);
            int n = smp.length;
            if (n < 3) continue;
            int on = 0, par = 0, parL = 0, lead = 0, idx = -1;
            boolean leadOpen = true;
            double onStart = Double.MAX_VALUE, onEnd = -1, parStart = Double.MAX_VALUE, parEnd = -1;
            for (double[] s : smp) {
                idx++;
                double[] cl = closest(r.pts, s[0], s[1], 0, nPts - 2);
                double d = cl[0];
                int seg = (int) cl[1];
                double along = r.cumDistM[seg] + (r.cumDistM[seg + 1] - r.cumDistM[seg]) * cl[2];
                double hr = heading(r.pts[seg * 2], r.pts[seg * 2 + 1], r.pts[seg * 2 + 2], r.pts[seg * 2 + 3]);
                double diff = angDiff(hr, s[2]);
                boolean same = diff < 35, opposite = diff > 145;
                if (d < 6 && (same || (opposite && b.oneway == 0))) {
                    on++;
                    onStart = Math.min(onStart, along);
                    onEnd = Math.max(onEnd, along);
                } else if (d >= 6 && d <= 40 && (same || (opposite && b.oneway == 0))) {
                    par++;
                    if (leadOpen) lead++;
                    parStart = Math.min(parStart, along);
                    parEnd = Math.max(parEnd, along);
                    // ¿a qué lado de la ruta queda el puente?
                    double kx = 111320 * Math.cos(Math.toRadians(s[0]));
                    double rx = (r.pts[seg * 2 + 3] - r.pts[seg * 2 + 1]) * kx, ry = (r.pts[seg * 2 + 2] - r.pts[seg * 2]) * 111320;
                    double px = (s[1] - r.pts[seg * 2 + 1]) * kx, py = (s[0] - r.pts[seg * 2]) * 111320;
                    if (rx * py - ry * px > 0) parL++;
                    continue;
                }
                if (lead > 0 || idx >= 3) leadOpen = false;
            }
            if (on >= 2) onSpans.add(new double[]{onStart, onEnd});
            if (on >= Math.max(3, n * 0.6)) {
                if (!hasRoadBeside(b, smp, roads)) continue;     // puente sobre un río: no hay nada que decidir
                Ev e = new Ev();
                e.take = true; e.alongM = onStart; e.name = b.name;
                out.add(e);
            } else if (on == 0 && ((par >= Math.max(4, n * 0.6) && parEnd - parStart >= 50) || lead >= 5)) {
                // al lado del puente desde que empieza (aunque la ruta gire debajo de él): hay que quedarse abajo
                Ev e = new Ev();
                e.take = false; e.alongM = parStart; e.name = b.name;
                e.side = parL * 2 >= par ? -1 : 1;
                out.add(e);
            }
        }
        // si la ruta ya va por encima de otro puente ahí (intercambiadores), «no subas» confundiría
        for (int i = out.size() - 1; i >= 0; i--) {
            Ev e = out.get(i);
            if (e.take) continue;
            for (double[] sp : onSpans) if (e.alongM > sp[0] - 100 && e.alongM < sp[1] + 100) { out.remove(i); break; }
        }
        Collections.sort(out, new Comparator<Ev>() {
            public int compare(Ev a, Ev b) { return Double.compare(a.alongM, b.alongM); }
        });
        // pedazos del mismo puente (o las dos calzadas) → un solo aviso; si la ruta sube, no se avisa «no subas» ahí
        List<Ev> res = new ArrayList<Ev>();
        for (Ev e : out) {
            Ev last = res.isEmpty() ? null : res.get(res.size() - 1);
            if (last != null && (e.alongM - last.alongM < 180 || (e.take && !last.take && e.alongM - last.alongM < 320))) {
                if (e.take && !last.take) res.set(res.size() - 1, e);     // «no subas» y enseguida «sube»: vale el «sube»
                continue;
            }
            if (e.alongM < 60) continue;            // ya estamos en él al salir
            res.add(e);
        }
        return res;
    }

    /** ¿Hay una vía normal (no puente) al lado del puente, en el mismo sentido? Es la de abajo. */
    private static boolean hasRoadBeside(Way b, double[][] smp, List<Way> roads) {
        int hits = 0;
        for (double[] s : smp) {
            boolean found = false;
            for (Way w : roads) {
                if (s[0] < w.minLa - 0.0005 || s[0] > w.maxLa + 0.0005 || s[1] < w.minLo - 0.0005 || s[1] > w.maxLo + 0.0005) continue;
                int m = w.ll.length / 2;
                if (m < 2) continue;
                double[] cl = closest(w.ll, s[0], s[1], 0, m - 2);
                if (cl[0] < 5 || cl[0] > 40) continue;
                int seg = (int) cl[1];
                double hw = heading(w.ll[seg * 2], w.ll[seg * 2 + 1], w.ll[seg * 2 + 2], w.ll[seg * 2 + 3]);
                double diff = angDiff(hw, s[2]);
                if (diff < 30 || (diff > 150 && w.oneway == 0) || (diff > 150 && w.oneway == -1)) { found = true; break; }
            }
            if (found) hits++;
        }
        return hits >= Math.max(2, smp.length * 0.4);
    }

    // ───────────────────────── durante la guía ─────────────────────────

    /** Texto del aviso más cercano (para la pantalla de guía) o null. */
    static volatile String chip;
    static volatile boolean chipTake;
    static volatile double chipDistM;

    /** Lo llama Nav.onLocation en cada posición. */
    static void check(final Context c, Nav.Route r, double alongM, boolean mph) {
        List<Ev> l = r == null ? null : r.elevados;
        String ch = null;
        if (c != null && !c.getSharedPreferences("launcher", 0).getBoolean("nav_elevados", true)) l = null;   // apagado en Ajustes
        if (l != null) {
            for (Ev e : l) {
                double toRamp = e.alongM - RAMP_M - alongM;
                if (e.alongM + 30 < alongM) continue;            // ya pasó
                if (toRamp > 700) break;
                final String what = e.take ? "Sube al paso elevado"
                    : "No subas al paso elevado: sigue por la " + (e.side < 0 ? "derecha" : "izquierda");
                ch = what;
                chipTake = e.take;
                chipDistM = Math.max(0, toRamp);
                if (c != null) {
                    String clip = e.take ? "elev_sube" : e.side < 0 ? "elev_no_der" : "elev_no_izq";
                    if (e.said == 0 && toRamp <= 420 && toRamp > 120) {
                        e.said = 1;
                        say(c, e, "En " + (mph ? Nav.fmtStepDist(toRamp, true) : Math.max(100, Math.round(toRamp / 50.0) * 50) + " metros") + ", "
                            + (e.take ? "sube al paso elevado" : "no subas al paso elevado; sigue por la " + (e.side < 0 ? "derecha" : "izquierda")), what,
                            mph, Voz.dist(toRamp), clip);
                    } else if (e.said < 2 && toRamp <= 120 && toRamp > -60) {
                        e.said = 2;
                        say(c, e, e.take ? "Sube al paso elevado" : "No subas al paso elevado. Mantente a la " + (e.side < 0 ? "derecha" : "izquierda") + ", por abajo", what,
                            mph, clip);
                    }
                }
                break;
            }
        }
        chip = ch;
    }

    private static void say(final Context c, final Ev e, String voice, final String title, boolean mph, String... clips) {
        // MAOZ 3.6: con la voz de MAOZ (frases grabadas); si no se puede, la del sistema
        boolean voiceOn = c.getSharedPreferences("launcher", 0).getBoolean("nav_voice", true);
        if (voiceOn && !(Voz.on(c, mph) && Voz.say(c, clips))) Nav.speakRaw(c, voice);
        if (!(c instanceof Activity) || NavFull.isOpen()) return;   // con la guía abierta ya está el letrero (no tapar el giro)
        final Activity a = (Activity) c;
        Nav.UI.post(new Runnable() { public void run() {
            try {
                Aviso.show(a, e.take ? "trending_up" : "alt_route", e.take ? Aviso.BLUE : Aviso.AMBER, title,
                    e.name != null && e.name.length() > 0 ? e.name : "Paso elevado adelante", 6000, null);
            } catch (Throwable ignored) { }
        } });
    }

    // ───────────────────────── geometría ─────────────────────────

    private static void reverse(Way w) {
        double[] ll = w.ll, o = new double[ll.length];
        int n = ll.length / 2;
        for (int i = 0; i < n; i++) { o[i * 2] = ll[(n - 1 - i) * 2]; o[i * 2 + 1] = ll[(n - 1 - i) * 2 + 1]; }
        w.ll = o;
    }

    /** Puntos cada «step» metros sobre la línea, con el rumbo de cada tramo: {lat, lon, rumbo}. */
    static double[][] sample(double[] ll, double step) {
        List<double[]> out = new ArrayList<double[]>();
        int n = ll.length / 2;
        double carry = 0;
        for (int i = 0; i + 1 < n; i++) {
            double la0 = ll[i * 2], lo0 = ll[i * 2 + 1], la1 = ll[i * 2 + 2], lo1 = ll[i * 2 + 3];
            double d = Lugares.dist(la0, lo0, la1, lo1);
            if (d < 0.5) continue;
            double h = heading(la0, lo0, la1, lo1);
            double pos = carry;
            while (pos <= d) {
                double t = pos / d;
                out.add(new double[]{la0 + (la1 - la0) * t, lo0 + (lo1 - lo0) * t, h});
                pos += step;
            }
            carry = pos - d;
        }
        return out.toArray(new double[0][]);
    }

    static double heading(double la0, double lo0, double la1, double lo1) {
        double dx = (lo1 - lo0) * Math.cos(Math.toRadians(la0)), dy = la1 - la0;
        double h = Math.toDegrees(Math.atan2(dx, dy));
        return h < 0 ? h + 360 : h;
    }

    static double angDiff(double a, double b) {
        double d = Math.abs(a - b) % 360;
        return d > 180 ? 360 - d : d;
    }

    /** {distancia m, índice de tramo, t} del punto más cercano de la línea. */
    static double[] closest(double[] pts, double lat, double lon, int lo, int hi) {
        double kx = 111320.0 * Math.max(0.1, Math.cos(Math.toRadians(lat))), ky = 111320.0;
        double bestD = Double.MAX_VALUE, bestT = 0;
        int bestI = lo;
        for (int i = lo; i <= hi; i++) {
            double ax = (pts[i * 2 + 1] - lon) * kx, ay = (pts[i * 2] - lat) * ky;
            double bx = (pts[i * 2 + 3] - lon) * kx, by = (pts[i * 2 + 2] - lat) * ky;
            double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
            double t = len2 > 1e-6 ? Math.max(0, Math.min(1, -(ax * dx + ay * dy) / len2)) : 0;
            double px = ax + dx * t, py = ay + dy * t;
            double d = px * px + py * py;
            if (d < bestD) { bestD = d; bestI = i; bestT = t; }
        }
        return new double[]{Math.sqrt(bestD), bestI, bestT};
    }
}
