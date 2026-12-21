package com.chat.demo.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.util.Base64;

import org.junit.jupiter.api.Test;

class CredentialCipherTest {

    static String randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    @Test
    void encryptsAndDecryptsWithoutStoringThePlainKey() {
        CredentialCipher cipher = new CredentialCipher(randomKey());

        String stored = cipher.encrypt("sk-secreta-123");

        assertThat(stored).startsWith("v1:").doesNotContain("sk-secreta-123");
        assertThat(cipher.decrypt(stored)).isEqualTo("sk-secreta-123");
    }

    @Test
    void theSameKeyEncryptsDifferentlyEachTime() {
        CredentialCipher cipher = new CredentialCipher(randomKey());

        assertThat(cipher.encrypt("sk-1")).isNotEqualTo(cipher.encrypt("sk-1"));
    }

    @Test
    void anotherMasterKeyOrATamperedValueCannotBeDecrypted() {
        String stored = new CredentialCipher(randomKey()).encrypt("sk-1");

        assertThatThrownBy(() -> new CredentialCipher(randomKey()).decrypt(stored))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LLM_CREDENTIALS_KEY");

        CredentialCipher cipher = new CredentialCipher(randomKey());
        String valid = cipher.encrypt("sk-1");
        byte[] bytes = Base64.getDecoder().decode(valid.substring(3));
        bytes[bytes.length - 1] ^= 1;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(bytes);
        assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutMasterKeyItIsNotConfiguredAndRefusesToWork() {
        CredentialCipher cipher = new CredentialCipher("  ");

        assertThat(cipher.isConfigured()).isFalse();
        assertThatThrownBy(() -> cipher.encrypt("sk-1")).hasMessageContaining("LLM_CREDENTIALS_KEY");
    }

    @Test
    void rejectsMasterKeysOfTheWrongSize() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);

        assertThatThrownBy(() -> new CredentialCipher(shortKey)).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> new CredentialCipher("no es base64!")).hasMessageContaining("base64");
    }
}
