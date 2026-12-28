package org.levimc.launcher.core.backup;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

import com.google.gson.JsonObject;

import org.junit.Test;

import java.nio.ByteBuffer;

public class LauncherBackupCodecTest {
    private static JsonObject payload() {
        JsonObject payload = new JsonObject();
        payload.addProperty("format", LauncherBackupFormat.FORMAT_VERSION);
        payload.addProperty("createdAt", "2026-12-28T00:00:00Z");
        payload.addProperty("secret", "sensitive");
        return payload;
    }

    @Test
    public void roundTripKeepsPayloadAndHidesPlaintext() throws Exception {
        byte[] sealed = LauncherBackupCodec.encrypt(payload(), "correct horse battery");
        String bytes = new String(sealed, java.nio.charset.StandardCharsets.ISO_8859_1);
        assertFalse(bytes.contains("sensitive"));
        JsonObject restored = LauncherBackupCodec.decrypt(sealed, "correct horse battery");
        assertEquals("sensitive", restored.get("secret").getAsString());
    }

    @Test
    public void wrongPasswordIsReported() throws Exception {
        byte[] sealed = LauncherBackupCodec.encrypt(payload(), "correct horse battery");
        LauncherBackupException error = assertThrows(LauncherBackupException.class,
                () -> LauncherBackupCodec.decrypt(sealed, "wrong password"));
        assertEquals(LauncherBackupException.Reason.WRONG_PASSWORD, error.reason());
    }

    @Test
    public void tamperedCiphertextIsRejected() throws Exception {
        byte[] sealed = LauncherBackupCodec.encrypt(payload(), "correct horse battery");
        sealed[sealed.length - 1] ^= 0x01;
        LauncherBackupException error = assertThrows(LauncherBackupException.class,
                () -> LauncherBackupCodec.decrypt(sealed, "correct horse battery"));
        assertEquals(LauncherBackupException.Reason.WRONG_PASSWORD, error.reason());
    }

    @Test
    public void futureEnvelopeVersionIsRejected() throws Exception {
        byte[] sealed = LauncherBackupCodec.encrypt(payload(), "correct horse battery");
        ByteBuffer.wrap(sealed).putInt(4, 99);
        LauncherBackupException error = assertThrows(LauncherBackupException.class,
                () -> LauncherBackupCodec.decrypt(sealed, "correct horse battery"));
        assertEquals(LauncherBackupException.Reason.UNSUPPORTED_VERSION, error.reason());
    }

    @Test
    public void nonBackupBytesAreRejected() {
        LauncherBackupException error = assertThrows(LauncherBackupException.class,
                () -> LauncherBackupCodec.decrypt("not a backup".getBytes(), "password"));
        assertEquals(LauncherBackupException.Reason.INVALID_FORMAT, error.reason());
    }
}
