package ec.mao.maozapk;

import android.location.Location;

/**
 * Sigue tu avance sobre la ruta: siguiente maniobra, metros que faltan,
 * cuándo hablar y cuándo recalcular.
 */
final class NavEngine {
    interface Voice { void say(String text); }

    final Route route;
    private final Voice voice;
    private int seg;                 // segmento actual de la polilínea
    private int next = 1;            // índice de la siguiente maniobra
    private int offCount;
    private boolean[] farDone, nearDone, nowDone;
    boolean arrived;

    // Estado para la pantalla.
    double distToNext, remainingM, remainingS;
    Route.Maneuver nextManeuver;
    double[] snapped;
    float heading;

    NavEngine(Route r, Voice v) {
        route = r;
        voice = v;
        int n = r.maneuvers.size();
        farDone = new boolean[n];
        nearDone = new boolean[n];
        nowDone = new boolean[n];
        if (n > 0) voice.say(r.maneuvers.get(0).verbal);
        nextManeuver = n > 1 ? r.maneuvers.get(1) : null;
        remainingM = r.totalM;
        remainingS = r.totalS;
    }

    /** Devuelve true si te saliste de la ruta y hay que recalcular. */
    boolean update(Location l) {
        if (arrived || route.pts.size() < 2) return false;
        double[] p = {l.getLatitude(), l.getLongitude()};
        int from = Math.max(0, seg - 3), to = Math.min(route.pts.size() - 2, seg + 60);
        double best = Double.MAX_VALUE, bestT = 0;
        int bestI = seg;
        for (int i = from; i <= to; i++) {
            double[] r = project(p, route.pts.get(i), route.pts.get(i + 1));
            if (r[0] < best) { best = r[0]; bestI = i; bestT = r[1]; }
        }
        boolean goodFix = !l.hasAccuracy() || l.getAccuracy() < 35;
        if (best > 55 && goodFix) {
            offCount++;
            if (offCount >= 3) { offCount = 0; return true; }
        } else {
            offCount = 0;
        }
        seg = bestI;
        double[] a = route.pts.get(seg), b = route.pts.get(seg + 1);
        snapped = new double[]{a[0] + (b[0] - a[0]) * bestT, a[1] + (b[1] - a[1]) * bestT};
        heading = (float) bearing(a, b);
        double along = route.cum[seg] + Route.dist(a, b) * bestT;
        remainingM = Math.max(0, route.totalM - along);
        remainingS = route.totalM > 0 ? route.totalS * remainingM / route.totalM : 0;

        while (next < route.maneuvers.size() && route.maneuvers.get(next).shapeIndex <= seg) next++;
        if (next >= route.maneuvers.size()) next = route.maneuvers.size() - 1;
        nextManeuver = route.maneuvers.get(next);
        distToNext = Math.max(0, route.cum[Math.min(nextManeuver.shapeIndex, route.cum.length - 1)] - along);

        boolean last = next == route.maneuvers.size() - 1;
        if (last && remainingM < 30) {
            arrived = true;
            voice.say("Ha llegado a su destino.");
            return false;
        }
        speak(l, last);
        return false;
    }

    private void speak(Location l, boolean last) {
        float v = l.hasSpeed() ? l.getSpeed() : 10f;
        boolean fast = v > 16.5f; // más de 60 km/h
        double far = fast ? 1000 : 400, near = fast ? 300 : 130, now = Math.max(30, v * 3.5);
        int i = next;
        String what = nextManeuver.verbal;
        if (distToNext <= now && !nowDone[i]) {
            nowDone[i] = nearDone[i] = farDone[i] = true;
            voice.say(last ? "Ha llegado a su destino." : what);
        } else if (distToNext <= near && distToNext > now && !nearDone[i]) {
            nearDone[i] = farDone[i] = true;
            voice.say("En " + Route.speakDist(distToNext) + ", " + lower(what));
        } else if (distToNext <= far && distToNext > near + 80 && !farDone[i]) {
            farDone[i] = true;
            voice.say("En " + Route.speakDist(distToNext) + ", " + lower(what));
        }
    }

    private static String lower(String s) {
        return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    /** {distancia en metros, t en [0,1]} del punto p al segmento a-b. */
    private static double[] project(double[] p, double[] a, double[] b) {
        double k = Math.cos(Math.toRadians(p[0])) * 111320.0, kl = 110540.0;
        double ax = a[1] * k, ay = a[0] * kl, bx = b[1] * k, by = b[0] * kl, px = p[1] * k, py = p[0] * kl;
        double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / len2));
        double cx = ax + t * dx, cy = ay + t * dy;
        return new double[]{Math.hypot(px - cx, py - cy), t};
    }

    static double bearing(double[] a, double[] b) {
        double la1 = Math.toRadians(a[0]), la2 = Math.toRadians(b[0]), dl = Math.toRadians(b[1] - a[1]);
        double y = Math.sin(dl) * Math.cos(la2);
        double x = Math.cos(la1) * Math.sin(la2) - Math.sin(la1) * Math.cos(la2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /** Ícono y si va espejado (para giros a la izquierda). */
    static int[] icon(int type) {
        switch (type) {
            case 9: case 18: case 20: case 23: case 37: return new int[]{R.drawable.ic_m_slight, 0};
            case 16: case 19: case 21: case 24: case 38: return new int[]{R.drawable.ic_m_slight, 1};
            case 10: case 2: return new int[]{R.drawable.ic_m_turn, 0};
            case 15: case 3: return new int[]{R.drawable.ic_m_turn, 1};
            case 11: return new int[]{R.drawable.ic_m_turn, 0};
            case 14: return new int[]{R.drawable.ic_m_turn, 1};
            case 12: return new int[]{R.drawable.ic_m_uturn, 1};
            case 13: return new int[]{R.drawable.ic_m_uturn, 0};
            case 26: case 27: return new int[]{R.drawable.ic_m_round, 0};
            case 4: case 5: case 6: return new int[]{R.drawable.ic_place, 0};
            default: return new int[]{R.drawable.ic_m_straight, 0};
        }
    }
}
