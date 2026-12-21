package com.chat.demo.llm;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Cifra las API keys de los proveedores antes de guardarlas en la base (AES-256-GCM).
 * <p>
 * La clave maestra sale de {@code app.llm.credentials-key} (variable LLM_CREDENTIALS_KEY):
 * 32 bytes en base64. Se genera una sola vez, por ejemplo con
 * {@code openssl rand -base64 32}, y se configura en el hosting. Sin ella no se pueden
 * guardar ni leer keys desde el panel (el resto de la aplicación funciona igual). Si se
 * pierde o se cambia, las keys guardadas ya no se pueden descifrar y hay que cargarlas de
 * nuevo.
 * <p>
 * Formato guardado: {@code "v1:" + base64(IV de 12 bytes + texto cifrado con el tag)}. Cada
 * valor usa un IV aleatorio, así que la misma key cifrada dos veces da textos distintos. GCM
 * además detecta si el dato fue alterado.
 */
@Component
public class CredentialCipher {

    private static final String PREFIX = "v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public CredentialCipher(LlmProperties properties) {
        this(properties.getCredentialsKey());
    }

    public CredentialCipher(String base64Key) {
        if (base64Key == null || base64Key.isBlank()) {
            this.key = null;
            return;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64Key.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("app.llm.credentials-key (LLM_CREDENTIALS_KEY) no es base64 válido. "
                    + "Generar una con: openssl rand -base64 32");
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalStateException("app.llm.credentials-key (LLM_CREDENTIALS_KEY) tiene que ser de "
                    + KEY_BYTES + " bytes en base64 (tiene " + bytes.length + "). Generar una con: openssl rand -base64 32");
        }
        this.key = new SecretKeySpec(bytes, "AES");
    }

    /** false = no hay clave maestra: no se pueden guardar ni leer keys desde el panel. */
    public boolean isConfigured() {
        return key != null;
    }

    public String encrypt(String plainText) {
        requireKey();
        if (plainText == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] out = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
            return PREFIX + Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo cifrar la API key", e);
        }
    }

    public String decrypt(String stored) {
        requireKey();
        if (stored == null) {
            return null;
        }
        if (!stored.startsWith(PREFIX)) {
            throw new IllegalStateException("API key guardada con un formato desconocido");
        }
        try {
            byte[] data = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (data.length <= IV_BYTES) {
                throw new IllegalStateException("API key guardada dañada");
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, data, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(data, IV_BYTES, data.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            // AEADBadTagException: la clave maestra cambió o el dato fue alterado.
            throw new IllegalStateException("No se pudo descifrar la API key guardada (¿cambió LLM_CREDENTIALS_KEY?)");
        }
    }

    private void requireKey() {
        if (key == null) {
            throw new IllegalStateException("Falta app.llm.credentials-key (LLM_CREDENTIALS_KEY): sin ella no se "
                    + "pueden guardar ni leer API keys de proveedores desde el panel");
        }
    }
}
