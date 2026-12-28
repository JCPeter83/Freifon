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
    static final int HEADER = 2;                // Akku in %, Mikrofon an/aus
    static final int FRAME = HEADER + PCM_BYTES;
    static final String SERVICE = "_freiphone._tcp.";

    private final SecretKeySpec key;
    private long sent = 0, received = 0;
    private final int out, in;            // Richtung, damit sich kein IV wiederholt

    private Protocol(byte[] k, boolean baby) {
        key = new SecretKeySpec(k, "AES");
        out = baby ? 0 : 1;
        in = 1 - out;
    }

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
        return new Protocol(hmac(k, "session", salt, nonce), true);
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
        return new Protocol(hmac(k, "session", salt, nonce), false);
    }

    private byte[] crypt(int mode, int direction, long number, byte[] data) throws GeneralSecurityException {
        byte[] iv = ByteBuffer.allocate(12).putInt(direction).putLong(number).array();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        return c.doFinal(data);
    }

    void write(DataOutputStream stream, byte[] data) throws IOException, GeneralSecurityException {
        byte[] enc = crypt(Cipher.ENCRYPT_MODE, out, sent++, data);
        stream.writeInt(enc.length);
        stream.write(enc);
        stream.flush();
    }

    /** size: erwartete Laenge im Klartext (Tonpaket oder Befehl). */
    byte[] read(DataInputStream stream, int size) throws IOException, GeneralSecurityException {
        int n = stream.readInt();
        if (n != size + 16) throw new IOException("Ungueltiges Paket");
        byte[] enc = new byte[n];
        stream.readFully(enc);
        return crypt(Cipher.DECRYPT_MODE, in, received++, enc);
    }
}
