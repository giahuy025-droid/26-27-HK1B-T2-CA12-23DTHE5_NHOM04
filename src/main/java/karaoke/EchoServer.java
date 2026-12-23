package karaoke;

import java.net.*;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class EchoServer {
    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : AudioConfig.UDP_PORT;
        try (DatagramSocket socket = new DatagramSocket(port)) {
            Set<SocketAddress> clients = ConcurrentHashMap.newKeySet();
            byte[] buf = new byte[2048];
            System.out.println("EchoServer lang nghe UDP cong " + port);

            while (true) {
                DatagramPacket in = new DatagramPacket(buf, buf.length);
                socket.receive(in);
                clients.add(in.getSocketAddress());
                for (SocketAddress c : clients) {
                    socket.send(new DatagramPacket(in.getData(), in.getLength(), c));
                }
            }
        }
    }
}