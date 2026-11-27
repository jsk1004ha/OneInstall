package io.github.muntashirakon.adb;

import org.junit.Test;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.cert.Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

/** Protocol tests use an in-process fake peer; production LocalAdbEngine rejects non-TLS peers. */
public class AdbTransportTest {
    private static final int VERSION = 0x01000001;
    private static final int MAX = 4096;

    @Test(timeout = 15000) public void replyIsFullyDrainedWhenPeerClosesBeforeReaderStarts() throws Exception {
        byte[] expected = new byte[6000];
        for (int i = 0; i < expected.length; i++) expected[i] = (byte) i;
        try (ServerSocket server = new ServerSocket(0)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            Future<?> peer = executor.submit(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream(); OutputStream out = socket.getOutputStream();
                    assertEquals(AdbProtocol.A_CNXN, read(in).command);
                    send(out, AdbProtocol.generateMessage(AdbProtocol.A_CNXN, VERSION, MAX, new byte[0]));
                    AdbProtocol.Message open = read(in);
                    send(out, AdbProtocol.generateReady(91, open.arg0));
                    send(out, AdbProtocol.generateWrite(91, open.arg0, expected, 0, 4000));
                    assertEquals(AdbProtocol.A_OKAY, read(in).command);
                    send(out, AdbProtocol.generateWrite(91, open.arg0, expected, 4000, 2000));
                    assertEquals(AdbProtocol.A_OKAY, read(in).command);
                    send(out, AdbProtocol.generateClose(91, open.arg0));
                    Thread.sleep(350);
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            try (AdbConnection connection = client(server.getLocalPort())) {
                assertTrue(connection.connect(3000, TimeUnit.MILLISECONDS, true));
                try (AdbStream stream = connection.open("exec:test")) {
                    Thread.sleep(150); // Exercise remote CLSE arriving before first read.
                    InputStream input = stream.openInputStream();
                    ByteArrayOutputStream result = new ByteArrayOutputStream();
                    byte[] small = new byte[103]; int n;
                    while ((n = input.read(small)) >= 0) result.write(small, 0, n);
                    assertArrayEquals(expected, result.toByteArray());
                    assertEquals(-1, input.read());
                    assertEquals(0, input.read(new byte[0]));
                }
                peer.get(5, TimeUnit.SECONDS);
            } finally { executor.shutdownNow(); }
        }
    }

    @Test(timeout = 15000) public void largeWriteWaitsForEachPacketAcknowledgement() throws Exception {
        byte[] payload = new byte[9000];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i * 17);
        try (ServerSocket server = new ServerSocket(0)) {
            ExecutorService executor = Executors.newSingleThreadExecutor();
            Future<?> peer = executor.submit(() -> {
                try (Socket socket = server.accept()) {
                    InputStream in = socket.getInputStream(); OutputStream out = socket.getOutputStream();
                    read(in);
                    send(out, AdbProtocol.generateMessage(AdbProtocol.A_CNXN, VERSION, MAX, new byte[0]));
                    AdbProtocol.Message open = read(in);
                    send(out, AdbProtocol.generateReady(92, open.arg0));
                    ByteArrayOutputStream received = new ByteArrayOutputStream();
                    while (received.size() < payload.length) {
                        AdbProtocol.Message packet = read(in);
                        assertEquals(AdbProtocol.A_WRTE, packet.command);
                        assertTrue(packet.payload.length <= MAX);
                        received.write(packet.payload);
                        Thread.sleep(60);
                        if (received.size() < payload.length)
                            assertEquals("Writer must wait for OKAY before sending more", 0, in.available());
                        send(out, AdbProtocol.generateReady(92, open.arg0));
                    }
                    assertArrayEquals(payload, received.toByteArray());
                    send(out, AdbProtocol.generateClose(92, open.arg0));
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            try (AdbConnection connection = client(server.getLocalPort())) {
                assertTrue(connection.connect(3000, TimeUnit.MILLISECONDS, true));
                try (AdbStream stream = connection.open("exec:test")) {
                    stream.openOutputStream().write(payload);
                }
                peer.get(5, TimeUnit.SECONDS);
            } finally { executor.shutdownNow(); }
        }
    }

    private static AdbProtocol.Message read(InputStream in) throws Exception {
        return AdbProtocol.Message.parse(in, VERSION, 1024 * 1024);
    }
    private static void send(OutputStream out, byte[] bytes) throws Exception { out.write(bytes); out.flush(); }
    private static AdbConnection client(int port) throws Exception {
        java.security.KeyPair keys = KeyPairGenerator.getInstance("RSA").generateKeyPair();
        Certificate certificate = new Certificate("X.509") {
            public byte[] getEncoded() { return new byte[0]; }
            public void verify(PublicKey key) {}
            public void verify(PublicKey key, String provider) {}
            public PublicKey getPublicKey() { return keys.getPublic(); }
            public String toString() { return "Fake ADB transport test certificate"; }
        };
        return new AdbConnection.Builder("127.0.0.1", port).setApi(30).setPrivateKey(keys.getPrivate())
            .setCertificate(certificate).build();
    }
}
