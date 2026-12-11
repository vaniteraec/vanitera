package ec.mao.gpscarro;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Al encender la radio, arranca solo el modo receptor si ya estaba elegido. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String mode = c.getSharedPreferences(Common.PREFS, Context.MODE_PRIVATE)
                .getString(Common.KEY_MODE, "");
        if (Common.MODE_RECEIVER.equals(mode)) {
            try {
                c.startForegroundService(new Intent(c, ReceiverService.class));
            } catch (Exception ignored) {
            }
        }
    }
}
