package io.github.muntashirakon.adb;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.junit.Assert.*;

/** Exercises the shipped SPAKE2 JNI and AES-GCM code on the actual Android ABI. */
@RunWith(AndroidJUnit4.class)
public class PairingCryptoDeviceTest {
    @Test public void correctCodeAuthenticatesAndModifiedCiphertextFails() {
        byte[] password = "123456tls-exporter-for-test".getBytes(StandardCharsets.UTF_8);
        PairingAuthCtx alice = PairingAuthCtx.createAlice(password);
        PairingAuthCtx bob = PairingAuthCtx.createBob(password);
        assertNotNull(alice); assertNotNull(bob);
        try {
            assertTrue(alice.initCipher(bob.getMsg()));
            assertTrue(bob.initCipher(alice.getMsg()));
            byte[] original = "peer-info".getBytes(StandardCharsets.UTF_8);
            assertArrayEquals(original, bob.decrypt(alice.encrypt(original)));
            byte[] tampered = alice.encrypt(original);
            tampered[tampered.length - 1] ^= 1;
            assertNull(bob.decrypt(tampered));
        } finally { alice.destroy(); bob.destroy(); Arrays.fill(password, (byte) 0); }
    }

    @Test public void differentPairingCodesCannotDecryptPeerInfo() {
        PairingAuthCtx alice = PairingAuthCtx.createAlice("123456-exporter".getBytes(StandardCharsets.UTF_8));
        PairingAuthCtx bob = PairingAuthCtx.createBob("654321-exporter".getBytes(StandardCharsets.UTF_8));
        assertNotNull(alice); assertNotNull(bob);
        try {
            assertTrue(alice.initCipher(bob.getMsg()));
            assertTrue(bob.initCipher(alice.getMsg()));
            assertNull(bob.decrypt(alice.encrypt(new byte[] {1, 2, 3})));
        } finally { alice.destroy(); bob.destroy(); }
    }
}
