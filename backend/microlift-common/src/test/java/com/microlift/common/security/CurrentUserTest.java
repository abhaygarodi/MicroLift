package com.microlift.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

class CurrentUserTest {

    private final JwtDecoder decoder = TestTokens.decoder();

    @Test
    void theCallerIsReadFromTheToken() {
        CurrentUser user = CurrentUser.from(decoder.decode(TestTokens.token(42, "DONOR")));

        assertThat(user.id()).isEqualTo(42);
        assertThat(user.roles()).containsExactly("DONOR");
        assertThat(user.kycStatus()).isEqualTo("VERIFIED");
        assertThat(user.isAdmin()).isFalse();
        assertThat(user.is(42L)).isTrue();
        assertThat(user.is(43L)).isFalse();
        assertThat(user.is(null)).isFalse();
    }

    @Test
    void ownersAndAdministratorsPassTheOwnershipCheck() {
        CurrentUser owner = CurrentUser.from(decoder.decode(TestTokens.token(7, "BENEFICIARY")));
        CurrentUser admin = CurrentUser.from(decoder.decode(TestTokens.token(1, "ADMIN")));

        assertThatCode(() -> owner.requireSelfOrAdmin(7L)).doesNotThrowAnyException();
        assertThatCode(() -> admin.requireSelfOrAdmin(7L)).doesNotThrowAnyException();
        assertThatThrownBy(() -> owner.requireSelfOrAdmin(8L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> owner.requireSelfOrAdmin(null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void aMissingTokenIsDenied() {
        assertThatThrownBy(() -> CurrentUser.from(null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void rolesBecomePrefixedAuthorities() {
        Jwt jwt = decoder.decode(TestTokens.token(1, "ADMIN", "DONOR"));

        assertThat(new MicroliftSecurityAutoConfiguration().jwtAuthenticationConverter().convert(jwt).getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                // Spring Security adds its own FACTOR_* marker; only the role authorities are ours.
                .filteredOn(authority -> authority.startsWith("ROLE_"))
                .containsExactlyInAnyOrder("ROLE_ADMIN", "ROLE_DONOR");
    }

    @Test
    void expiredForgedAndForeignTokensAreRejected() {
        assertThatThrownBy(() -> decoder.decode(TestTokens.expiredToken(1, "ADMIN")))
                .isInstanceOf(JwtValidationException.class);
        assertThatThrownBy(() -> decoder.decode(TestTokens.forgedToken(1, "ADMIN")))
                .isInstanceOf(BadJwtException.class);
        assertThatThrownBy(() -> decoder.decode(TestTokens.tokenFromAnotherIssuer(1, "ADMIN")))
                .isInstanceOf(JwtValidationException.class);
        assertThatThrownBy(() -> decoder.decode("not-a-token")).isInstanceOf(BadJwtException.class);
    }

    @Test
    void theDecoderCannotBeBuiltWithoutTheAddressOfTheKeys() {
        assertThatThrownBy(() -> new MicroliftSecurityAutoConfiguration().jwtDecoder(" ", JwtClaims.DEFAULT_ISSUER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_JWKS_URI");
    }
}
