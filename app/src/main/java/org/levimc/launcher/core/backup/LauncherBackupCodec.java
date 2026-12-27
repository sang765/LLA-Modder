package org.levimc.launcher.core.backup;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

public final class LauncherBackupCodec {
    private static final byte[] MAGIC = {'L', 'L', 'A', 'M'};
    private static final int ENVELOPE_VERSION = 1;
    private static final int KDF_ITERATIONS = 210_000;
    private static final int SALT_BYTES = 16;
    private static final int IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int MAX_BACKUP_BYTES = 48 * 1024 * 1024;
    private static final int MAX_KDF_ITERATIONS = 2_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private LauncherBackupCodec() {
    }

    public static byte[] encrypt(JsonObject payload, String password) throws LauncherBackupException {
        if (payload == null) throw new LauncherBackupException(
                LauncherBackupException.Reason.INVALID_FORMAT, "Missing backup payload");
        if (password == null || password.isEmpty()) throw new LauncherBackupException(
                LauncherBackupException.Reason.INVALID_FORMAT, "Missing backup password");
        try {
            byte[] plain = payload.toString().getBytes(StandardCharsets.UTF_8);
            byte[] salt = new byte[SALT_BYTES];
            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(salt);
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, deriveKey(password, salt, KDF_ITERATIONS),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] sealed = cipher.doFinal(plain);
            if (sealed.length + 64 > MAX_BACKUP_BYTES) throw new LauncherBackupException(
                    LauncherBackupException.Reason.TOO_LARGE, "Backup is too large");
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.write(MAGIC);
            out.writeInt(ENVELOPE_VERSION);
            out.writeInt(KDF_ITERATIONS);
            out.writeShort(salt.length);
            out.write(salt);
            out.writeShort(iv.length);
            out.write(iv);
            out.writeInt(sealed.length);
            out.write(sealed);
            out.flush();
            return bytes.toByteArray();
        } catch (GeneralSecurityException | IOException error) {
            throw new LauncherBackupException(
                    LauncherBackupException.Reason.CORRUPTED, "Could not encrypt backup", error);
        }
    }

    public static JsonObject decrypt(byte[] sealedBackup, String password) throws LauncherBackupException {
        if (sealedBackup == null || sealedBackup.length == 0) throw new LauncherBackupException(
                LauncherBackupException.Reason.INVALID_FORMAT, "Backup is empty");
        if (sealedBackup.length > MAX_BACKUP_BYTES) throw new LauncherBackupException(
                LauncherBackupException.Reason.TOO_LARGE, "Backup is too large");
        if (password == null || password.isEmpty()) throw new LauncherBackupException(
                LauncherBackupException.Reason.WRONG_PASSWORD, "Missing backup password");
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(sealedBackup));
            byte[] magic = new byte[MAGIC.length];
            in.readFully(magic);
            if (!Arrays.equals(magic, MAGIC)) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Not an LLAM backup");
            int envelopeVersion = in.readInt();
            if (envelopeVersion != ENVELOPE_VERSION) throw new LauncherBackupException(
                    LauncherBackupException.Reason.UNSUPPORTED_VERSION, "Unsupported backup envelope");
            int iterations = in.readInt();
            if (iterations <= 0 || iterations > MAX_KDF_ITERATIONS) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Invalid key derivation settings");
            int saltLength = in.readUnsignedShort();
            if (saltLength < 8 || saltLength > 64) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Invalid salt");
            byte[] salt = new byte[saltLength];
            in.readFully(salt);
            int ivLength = in.readUnsignedShort();
            if (ivLength != IV_BYTES) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Invalid nonce");
            byte[] iv = new byte[ivLength];
            in.readFully(iv);
            int cipherLength = in.readInt();
            if (cipherLength < GCM_TAG_BITS / 8 || cipherLength > in.available()) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Invalid backup length");
            byte[] ciphertext = new byte[cipherLength];
            in.readFully(ciphertext);
            if (in.available() != 0) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Unexpected backup data");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(password, salt, iterations),
                    new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plain = cipher.doFinal(ciphertext);
            JsonElement parsed = JsonParser.parseString(new String(plain, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) throw new LauncherBackupException(
                    LauncherBackupException.Reason.INVALID_FORMAT, "Backup content is not an object");
            JsonObject payload = parsed.getAsJsonObject();
            JsonElement format = payload.get("format");
            if (format == null || !format.isJsonPrimitive()
                    || format.getAsInt() != LauncherBackupFormat.FORMAT_VERSION) throw new LauncherBackupException(
                    LauncherBackupException.Reason.UNSUPPORTED_VERSION, "Unsupported backup content");
            return payload;
        } catch (AEADBadTagException error) {
            throw new LauncherBackupException(
                    LauncherBackupException.Reason.WRONG_PASSWORD, "Wrong password or damaged backup", error);
        } catch (LauncherBackupException error) {
            throw error;
        } catch (GeneralSecurityException | IOException | RuntimeException error) {
            throw new LauncherBackupException(
                    LauncherBackupException.Reason.CORRUPTED, "Could not read backup", error);
        }
    }

    private static SecretKeySpec deriveKey(String password, byte[] salt, int iterations)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
        try {
            byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec).getEncoded();
            return new SecretKeySpec(key, "AES");
        } finally {
            spec.clearPassword();
        }
    }
}
