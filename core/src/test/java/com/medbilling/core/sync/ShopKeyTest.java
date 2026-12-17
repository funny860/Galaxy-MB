package com.medbilling.core.sync;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

class ShopKeyTest {
    @Test
    void keysAreSixteenEasyToReadCharacters() {
        String k = ShopKey.generate();
        assertThat(k).matches("[ABCDEFGHJKLMNPQRSTUVWXYZ23456789]{16}").isNotEqualTo(ShopKey.generate());
        assertThat(ShopKey.display("ABCDEFGHJKLMNPQR")).isEqualTo("ABCD-EFGH-JKLM-NPQR");
        assertThat(ShopKey.normalize(" abcd efgh-jklm npqr ")).isEqualTo("ABCDEFGHJKLMNPQR");
        assertThatThrownBy(() -> ShopKey.normalize("ABCD-EFGH")).hasMessage("The shop key has 16 letters and digits");
        assertThatThrownBy(() -> ShopKey.normalize("ABCD-EFGH-JKLM-NPQ0"))
                .hasMessage("The shop key has 16 letters and digits");
    }

    @Test
    void sealedTextOpensOnlyWithTheSameKeyAndPurpose() {
        SecretKey key = ShopKey.derive("ABCDEFGHJKLMNPQR");
        assertThat(key.getEncoded()).hasSize(32).isEqualTo(ShopKey.derive("ABCDEFGHJKLMNPQR").getEncoded());
        byte[] sealed = Sealed.seal(key, "sync", "Ravi Kumar".getBytes(UTF_8));
        assertThat(new String(sealed, ISO_8859_1)).doesNotContain("Ravi");
        assertThat(new String(Sealed.open(key, "sync", sealed), UTF_8)).isEqualTo("Ravi Kumar");
        assertThatThrownBy(() -> Sealed.open(ShopKey.derive("BCDEFGHJKLMNPQRS"), "sync", sealed))
                .isInstanceOf(WrongKeyException.class).hasMessage("Wrong shop key");
        assertThatThrownBy(() -> Sealed.open(key, "join", sealed)).isInstanceOf(WrongKeyException.class);
        assertThatThrownBy(() -> Sealed.open(key, "sync", new byte[5])).isInstanceOf(WrongKeyException.class);
    }
}
