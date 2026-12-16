package com.artbid.member.auth;

import com.artbid.member.domain.MemberRole;
import io.jsonwebtoken.security.WeakKeyException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class JwtProductionConfigurationTest {

    private static final String TEST_SIGNING_KEY = "test-only-32-byte-minimum-signing-key";

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(PropertyPlaceholderAutoConfiguration.class))
            .withUserConfiguration(JwtTokenProvider.class);

    private final ApplicationContextRunner production = contextRunner
            .withPropertyValues("spring.profiles.active=prod");

    @Test
    void localContextUsesDevelopmentKeyWhenEnvironmentKeyIsMissing() {
        contextRunner.run(context -> assertThat(context).hasSingleBean(JwtTokenProvider.class));
    }

    @Test
    void productionRejectsMissingOrBlankEnvironmentKey() {
        production.run(context -> assertThat(context.getStartupFailure())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("JWT_SECRET"));
        production.withPropertyValues("JWT_SECRET=").run(context -> assertThat(context.getStartupFailure())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("JWT_SECRET"));
    }

    @Test
    void productionRejectsDevelopmentKeyEvenWhenExplicitlySet() {
        production.withPropertyValues("JWT_SECRET=${app.jwt.development-secret}")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(IllegalStateException.class)
                        .hasStackTraceContaining("JWT_SECRET"));
    }

    @Test
    void productionRejectsWeakSigningKey() {
        production.withPropertyValues("JWT_SECRET=short")
                .run(context -> assertThat(context.getStartupFailure())
                        .hasRootCauseInstanceOf(WeakKeyException.class));
    }

    @Test
    void productionUsesExplicitSigningKey() {
        production.withPropertyValues("JWT_SECRET=" + TEST_SIGNING_KEY)
                .run(context -> {
                    JwtTokenProvider provider = context.getBean(JwtTokenProvider.class);
                    String token = provider.generateToken(7L, MemberRole.BIDDER);
                    JwtTokenProvider verifier = new JwtTokenProvider(TEST_SIGNING_KEY, 60_000);
                    assertThat(verifier.parse(token).memberId()).isEqualTo(7L);
                });
    }
}
