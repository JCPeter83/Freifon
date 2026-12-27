package de.freiphone;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Kopplung per 6-stelligem Code und AES-GCM-verschluesselte Tonpakete. */
final class Protocol {
    static final int PORT = 50505;
    static final int RATE = 8000;
    static final int PCM_BYTES = 1600;          // 100 ms, 16 Bit mono
    static final int FRAME = 1 + PCM_BYTES;     // Akku in % + Ton
    static final String SERVICE = "_freiphone._tcp.";

    private final SecretKeySpec key;
    private long counter = 0;

    private Protocol(byte[] k) { key = new SecretKeySpec(k, "AES"); }

    private static byte[] hmac(byte[] k, String label, byte[] a, byte[] b) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(k, "HmacSHA256"));
        m.update(label.getBytes(StandardCharsets.UTF_8));
        m.update(a);
        m.update(b);
        return m.doFinal();
    }

    private static byte[] random() {
        byte[] r = new byte[16];
        new SecureRandom().nextBytes(r);
        return r;
    }

    /** Babygeraet: prueft den Code des Elterngeraets. */
    static Protocol server(String code, DataInputStream in, DataOutputStream out)
            throws IOException, GeneralSecurityException {
        byte[] salt = random(), nonce = new byte[16], proof = new byte[32];
        out.write(salt);
        out.flush();
        in.readFully(nonce);
        in.readFully(proof);
        byte[] k = code.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(proof, hmac(k, "client", salt, nonce)))
            throw new GeneralSecurityException("Falscher Code");
        out.writeByte(1);
        out.flush();
        return new Protocol(hmac(k, "session", salt, nonce));
    }

    /** Elterngeraet. */
    static Protocol client(String code, DataInputStream in, DataOutputStream out)
            throws IOException, GeneralSecurityException {
        byte[] salt = new byte[16], nonce = random();
        in.readFully(salt);
        byte[] k = code.getBytes(StandardCharsets.UTF_8);
        out.write(nonce);
        out.write(hmac(k, "client", salt, nonce));
        out.flush();
        if (in.read() != 1) throw new GeneralSecurityException("Falscher Code");
        return new Protocol(hmac(k, "session", salt, nonce));
    }

    private byte[] crypt(int mode, byte[] data) throws GeneralSecurityException {
        byte[] iv = ByteBuffer.allocate(12).putLong(4, counter++).array();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        return c.doFinal(data);
    }

    void write(DataOutputStream out, byte[] frame) throws IOException, GeneralSecurityException {
        byte[] enc = crypt(Cipher.ENCRYPT_MODE, frame);
        out.writeInt(enc.length);
        out.write(enc);
        out.flush();
    }

    byte[] read(DataInputStream in) throws IOException, GeneralSecurityException {
        int n = in.readInt();
        if (n != FRAME + 16) throw new IOException("Ungueltiges Paket");
        byte[] enc = new byte[n];
        in.readFully(enc);
        return crypt(Cipher.DECRYPT_MODE, enc);
    }
}
