package ec.mao.maozapk;

import java.security.Provider;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Android 8 no habla TLS 1.3, que exigen algunos servidores nuevos (rutas, búsqueda).
 * Se usa Conscrypt (de Google) para esas conexiones, con la confianza del sistema
 * más los certificados raíz que trae la app.
 */
final class Net {
    private Net() {}

    private static boolean done;

    static synchronized void init() {
        if (done) return;
        done = true;
        try {
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init((java.security.KeyStore) null);
            Provider p = org.conscrypt.Conscrypt.newProvider();
            SSLContext ctx = SSLContext.getInstance("TLS", p);
            ctx.init(null, tmf.getTrustManagers(), null);
            HttpsURLConnection.setDefaultSSLSocketFactory(ctx.getSocketFactory());
            android.util.Log.i("MAOZAPK", "TLS moderno activado (Conscrypt)");
        } catch (Throwable t) {
            android.util.Log.i("MAOZAPK", "Conscrypt no disponible: " + t);
        }
    }
}
