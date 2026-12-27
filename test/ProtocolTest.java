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
            } catch (Exception e) { System.out.println("Server: " + e.getMessage()); } });
            t.start();
            try (Socket s = new Socket("127.0.0.1", ss.getLocalPort())) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                Protocol p = Protocol.client(code, in, new DataOutputStream(s.getOutputStream()));
                System.out.println(code + " ok=" + (Arrays.equals(f, p.read(in)) && Arrays.equals(f, p.read(in))));
            } catch (Exception e) { System.out.println(code + " abgelehnt: " + e.getMessage()); }
            t.join(); ss.close();
        }
    }
}
