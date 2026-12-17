package com.medbilling.core.sync;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Asks the shop network which main counters are there. */
public final class CounterFinder {
    static final String FIND = "MEDBILLING-FIND";
    static final String MAIN = "MEDBILLING-MAIN|";

    private CounterFinder() {
    }

    /** Sends the question to {@code target} (usually the broadcast address) and collects answers for {@code wait}. */
    public static List<FoundMain> find(InetSocketAddress target, Duration wait) {
        Map<String, FoundMain> found = new LinkedHashMap<>();
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            byte[] ask = FIND.getBytes(UTF_8);
            socket.send(new DatagramPacket(ask, ask.length, target));
            long end = System.nanoTime() + wait.toNanos();
            byte[] buffer = new byte[1024];
            while (true) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) {
                    break;
                }
                socket.setSoTimeout((int) left);
                DatagramPacket answer = new DatagramPacket(buffer, buffer.length);
                try {
                    socket.receive(answer);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String address = answer.getAddress().getHostAddress();
                read(new String(answer.getData(), 0, answer.getLength(), UTF_8), address)
                        .ifPresent(main -> found.putIfAbsent(address, main));
            }
        } catch (IOException e) {
            // no network to ask on: nothing found
        }
        return List.copyOf(found.values());
    }

    /** The answer a main counter sends. */
    static String answer(String shopName, int port) {
        return MAIN + shopName + "|" + port;
    }

    private static java.util.Optional<FoundMain> read(String text, String address) {
        int bar = text.lastIndexOf('|');
        if (!text.startsWith(MAIN) || bar < MAIN.length() - 1) {
            return java.util.Optional.empty();
        }
        try {
            int port = Integer.parseInt(text.substring(bar + 1));
            return java.util.Optional.of(new FoundMain(text.substring(MAIN.length(), bar), address, port));
        } catch (NumberFormatException e) {
            return java.util.Optional.empty();
        }
    }
}
