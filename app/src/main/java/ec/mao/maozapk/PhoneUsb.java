package ec.mao.maozapk;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import android.mtp.MtpConstants;
import android.mtp.MtpDevice;
import android.mtp.MtpDeviceInfo;
import android.mtp.MtpObjectInfo;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Música del teléfono conectado por cable USB (modo "Transferencia de archivos").
 * Lee la lista de canciones por MTP y copia cada canción a la caché para reproducirla.
 */
final class PhoneUsb {
    private PhoneUsb() {}

    private static MtpDevice dev;
    static String name = "Teléfono";
    private static final String[] EXT = {".mp3", ".m4a", ".aac", ".flac", ".wav", ".ogg", ".opus", ".wma"};
    private static final List<String> SKIP = Arrays.asList("android", "dcim", "pictures", "movies", "whatsapp",
            "telegram", "screenshots", "documents", ".thumbnails", "alarms", "notifications", "ringtones");

    static UsbDevice find(UsbManager um) {
        for (UsbDevice d : um.getDeviceList().values()) {
            for (int i = 0; i < d.getInterfaceCount(); i++) {
                UsbInterface it = d.getInterface(i);
                if (it.getInterfaceClass() == 6) return d;
                if (it.getInterfaceClass() == 255 && it.getName() != null && it.getName().toUpperCase(Locale.ROOT).contains("MTP")) return d;
            }
        }
        return null;
    }

    static synchronized boolean open(Context c, UsbDevice d) {
        close();
        UsbManager um = c.getSystemService(UsbManager.class);
        UsbDeviceConnection con = um.openDevice(d);
        if (con == null) return false;
        MtpDevice m = new MtpDevice(d);
        if (!m.open(con)) { con.close(); return false; }
        dev = m;
        MtpDeviceInfo info = m.getDeviceInfo();
        name = info != null && info.getModel() != null ? info.getModel() : "Teléfono";
        return true;
    }

    static synchronized boolean connected() { return dev != null; }

    static synchronized void close() {
        if (dev != null) { try { dev.close(); } catch (Exception ignored) {} }
        dev = null;
    }

    /** Recorre carpetas del teléfono buscando canciones (máximo 3000). */
    static List<Library.Song> listAudio() {
        List<Library.Song> out = new ArrayList<>();
        MtpDevice m;
        synchronized (PhoneUsb.class) { m = dev; }
        if (m == null) return out;
        int[] storages = m.getStorageIds();
        if (storages == null) return out;
        int visited = 0;
        for (int sid : storages) {
            ArrayDeque<int[]> queue = new ArrayDeque<>(); // {handle, depth}
            ArrayDeque<String> names = new ArrayDeque<>();
            queue.add(new int[]{0xFFFFFFFF, 0});
            names.add("");
            while (!queue.isEmpty() && visited < 6000 && out.size() < 3000) {
                int[] cur = queue.poll();
                String folder = names.poll();
                int[] hs;
                synchronized (PhoneUsb.class) {
                    if (dev == null) return out;
                    hs = m.getObjectHandles(sid, 0, cur[0]);
                }
                if (hs == null) continue;
                for (int h : hs) {
                    visited++;
                    MtpObjectInfo info;
                    synchronized (PhoneUsb.class) {
                        if (dev == null) return out;
                        info = m.getObjectInfo(h);
                    }
                    if (info == null) continue;
                    String n = info.getName() == null ? "" : info.getName();
                    if (info.getFormat() == MtpConstants.FORMAT_ASSOCIATION) {
                        if (cur[1] < 6 && !n.startsWith(".") && !SKIP.contains(n.toLowerCase(Locale.ROOT))) {
                            queue.add(new int[]{h, cur[1] + 1});
                            names.add(n);
                        }
                        continue;
                    }
                    String low = n.toLowerCase(Locale.ROOT);
                    String ext = null;
                    for (String e : EXT) if (low.endsWith(e)) { ext = e; break; }
                    if (ext == null || info.getCompressedSize() < 150_000) continue;
                    Library.Song s = new Library.Song();
                    s.mtp = h;
                    s.ext = ext;
                    s.title = n.substring(0, n.length() - ext.length()).replace('_', ' ').trim();
                    s.artist = "";
                    s.folder = folder;
                    s.usb = true;
                    s.phone = true;
                    s.path = "mtp:" + h;
                    out.add(s);
                }
            }
        }
        Collections.sort(out, Comparator.comparing(a -> a.title.toLowerCase(Locale.ROOT)));
        return out;
    }

    /** Copia una canción del teléfono a la caché. Devuelve el archivo o null. */
    static File fetch(Context c, Library.Song s) {
        File dir = new File(c.getCacheDir(), "telefono");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        File f = new File(dir, s.mtp + s.ext);
        if (f.exists() && f.length() > 0) return f;
        boolean ok;
        synchronized (PhoneUsb.class) {
            if (dev == null) return null;
            ok = dev.importFile(s.mtp, f.getAbsolutePath());
        }
        if (!ok) { //noinspection ResultOfMethodCallIgnored
            f.delete(); return null; }
        trim(dir);
        return f;
    }

    private static void trim(File dir) {
        File[] fs = dir.listFiles();
        if (fs == null || fs.length <= 8) return;
        Arrays.sort(fs, Comparator.comparingLong(File::lastModified));
        for (int i = 0; i < fs.length - 8; i++) { //noinspection ResultOfMethodCallIgnored
            fs[i].delete(); }
    }
}
