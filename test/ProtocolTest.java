package de.freiphone;
import java.io.*; import java.net.*; import java.util.Arrays;
public class ProtocolTest {
    public static void main(String[] a) throws Exception {
        for (String code : new String[]{"123456", "000000"}) {
            ServerSocket ss = new ServerSocket(0);
            byte[] f = new byte[Protocol.FRAME]; new java.util.Random(1).nextBytes(f);
            Thread t = new Thread(() -> { try (Socket s = ss.accept()) {
                DataOutputStream o = new DataOutputStream(s.getOutputStream());
                Protocol p = Protocol.server("123456", new DataInputStream(s.getInputStream()), o);
                p.write(o, f); p.write(o, f);
                System.out.println("Befehl ok=" + (p.read(new DataInputStream(s.getInputStream()), 1)[0] == 1));
            } catch (Exception e) { System.out.println("Server: " + e.getMessage()); } });
            t.start();
            try (Socket s = new Socket("127.0.0.1", ss.getLocalPort())) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                DataOutputStream out = new DataOutputStream(s.getOutputStream());
                Protocol p = Protocol.client(code, in, out);
                System.out.println(code + " ok=" + (Arrays.equals(f, p.read(in, Protocol.FRAME)) && Arrays.equals(f, p.read(in, Protocol.FRAME))));
                p.write(out, new byte[]{1});
            } catch (Exception e) { System.out.println(code + " abgelehnt: " + e.getMessage()); }
            t.join(); ss.close();
        }
    }
}
