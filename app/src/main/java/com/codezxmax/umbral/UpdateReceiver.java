package com.codezxmax.umbral;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** Respuesta del instalador de Android a una actualización de Umbral. */
public class UpdateReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android pide confirmar con el control: se abre su ventana de instalación.
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    c.startActivity(confirm);
                } catch (RuntimeException e) {
                    Updater.busy = false;
                }
            }
            return;
        }
        // Si salió bien, Android cierra Umbral y abre la versión nueva; si no, se puede reintentar.
        Updater.busy = false;
    }
}
