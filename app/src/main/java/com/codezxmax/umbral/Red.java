package com.codezxmax.umbral;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Dirección de la tele en la red de la casa (la que va en el código QR). */
final class Red {

    private Red() {
    }

    /** IPv4 de la red que Android usa ahora (wifi o cable). null si no hay red. */
    static String ipLocal(Context c) {
        List<String> l = new ArrayList<>();
        redActiva(c, l);
        if (l.isEmpty()) l = ips(c);
        return l.isEmpty() ? null : l.get(0);
    }

    /** Las de la red que Android usa ahora. */
    private static void redActiva(Context c, List<String> l) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm != null ? cm.getActiveNetwork() : null;
            LinkProperties lp = n != null ? cm.getLinkProperties(n) : null;
            if (lp != null) {
                for (LinkAddress la : lp.getLinkAddresses()) agregar(l, la.getAddress());
            }
        } catch (RuntimeException e) {
            // sin permiso o sin servicio: se usa la lista de interfaces
        }
    }

    /** Todas las IPv4 útiles: primero la de la red activa, después las demás (por si el celular está en otra). */
    static List<String> ips(Context c) {
        List<String> l = new ArrayList<>();
        redActiva(c, l);
        String ip = ipInterfaces();
        if (ip != null && !l.contains(ip)) l.add(ip);
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a.isSiteLocalAddress()) agregar(l, a);
                }
            }
        } catch (SocketException | RuntimeException e) {
            // lo que se alcanzó a juntar
        }
        return l;
    }

    private static void agregar(List<String> l, InetAddress a) {
        if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) return;
        String s = a.getHostAddress();
        if (s != null && !l.contains(s)) l.add(s);
    }

    /** IPv4 de wifi o cable según el nombre de la interfaz; si no, la primera dirección privada. */
    private static String ipInterfaces() {
        try {
            String otra = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    String nombre = ni.getName();
                    if (nombre.startsWith("wlan") || nombre.startsWith("eth")) return a.getHostAddress();
                    if (otra == null && a.isSiteLocalAddress()) otra = a.getHostAddress();
                }
            }
            return otra;
        } catch (SocketException | RuntimeException e) {
            return null;
        }
    }
}
