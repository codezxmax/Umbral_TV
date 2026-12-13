package com.codezxmax.umbral;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;

/** Dirección de la tele en la red de la casa (la que va en el código QR). */
final class Red {

    private Red() {
    }

    /** IPv4 de wifi o cable; si no, la primera dirección privada que tenga. null si no hay red. */
    static String ipLocal() {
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
