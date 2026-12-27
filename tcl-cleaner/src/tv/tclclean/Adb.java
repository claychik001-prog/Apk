package tv.tclclean;

import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.security.*;
import java.security.interfaces.RSAPublicKey;

/** Minimal ADB client: just enough to authenticate and run shell commands. */
public class Adb implements Closeable {
    static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;

    private final Socket socket = new Socket();
    private final DataInputStream in;
    private final OutputStream out;
    private int nextId = 1;

    private static final class Msg {
        int cmd, arg0, arg1;
        byte[] data;
    }

    public Adb(String host, int port, KeyPair key) throws Exception {
        socket.connect(new InetSocketAddress(host, port), 5000);
        socket.setSoTimeout(15000);
        in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        out = socket.getOutputStream();
        send(CNXN, 0x01000000, 4096, "host::\0".getBytes("UTF-8"));
        boolean signed = false, offered = false;
        while (true) {
            Msg m = read();
            if (m.cmd == CNXN) return;
            if (m.cmd != AUTH || m.arg0 != 1) throw new IOException("Unexpected reply from adbd");
            if (!signed) {
                send(AUTH, 2, 0, sign(key.getPrivate(), m.data));
                signed = true;
            } else if (!offered) {
                socket.setSoTimeout(60000); // the person has to press Allow on the TV
                send(AUTH, 3, 0, publicKey((RSAPublicKey) key.getPublic()));
                offered = true;
            } else {
                throw new IOException("Key was not accepted");
            }
        }
    }

    public String shell(String command) throws IOException {
        socket.setSoTimeout(30000);
        int local = nextId++, remote = 0;
        send(OPEN, local, 0, ("shell:" + command + "\0").getBytes("UTF-8"));
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        boolean opened = false;
        while (true) {
            Msg m = read();
            if (m.arg1 != local) continue;
            if (m.cmd == OKAY) {
                opened = true;
                remote = m.arg0;
            } else if (m.cmd == WRTE) {
                result.write(m.data);
                send(OKAY, local, m.arg0, new byte[0]);
            } else if (m.cmd == CLSE) {
                if (!opened) throw new IOException("Command refused: " + command);
                send(CLSE, local, remote, new byte[0]);
                return result.toString("UTF-8");
            }
        }
    }

    public void close() throws IOException { socket.close(); }

    private void send(int cmd, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        ByteBuffer buffer = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(cmd).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~cmd).put(data);
        out.write(buffer.array());
        out.flush();
    }

    private Msg read() throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer buffer = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.cmd = buffer.getInt();
        m.arg0 = buffer.getInt();
        m.arg1 = buffer.getInt();
        int length = buffer.getInt();
        if (length < 0 || length > 1 << 20) throw new IOException("Bad packet");
        m.data = new byte[length];
        in.readFully(m.data);
        return m;
    }

    // The token is already a SHA-1 sized digest, so it is wrapped and signed without hashing again.
    static byte[] sign(PrivateKey key, byte[] token) throws GeneralSecurityException {
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};
        Signature s = Signature.getInstance("NONEwithRSA");
        s.initSign(key);
        s.update(prefix);
        s.update(token);
        return s.sign();
    }

    // Android's own RSA public key layout: length, n0inv, modulus, R^2 mod n, exponent.
    static byte[] publicKey(RSAPublicKey key) throws IOException {
        BigInteger n = key.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64);
        b.putInt(r32.subtract(n.mod(r32).modInverse(r32)).intValue());
        putWords(b, n);
        putWords(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        b.putInt(key.getPublicExponent().intValue());
        return (base64(b.array()) + " tclclean@tv\0").getBytes("UTF-8");
    }

    private static void putWords(ByteBuffer b, BigInteger value) {
        for (int i = 0; i < 64; i++) b.putInt(value.shiftRight(32 * i).intValue());
    }

    static String base64(byte[] data) {
        String abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int left = data.length - i;
            int v = (data[i] & 0xff) << 16 | (left > 1 ? (data[i + 1] & 0xff) << 8 : 0) | (left > 2 ? data[i + 2] & 0xff : 0);
            s.append(abc.charAt(v >> 18)).append(abc.charAt(v >> 12 & 63))
                    .append(left > 1 ? abc.charAt(v >> 6 & 63) : '=').append(left > 2 ? abc.charAt(v & 63) : '=');
        }
        return s.toString();
    }
}
