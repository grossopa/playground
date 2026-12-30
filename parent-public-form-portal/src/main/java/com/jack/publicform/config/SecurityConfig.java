package com.jack.publicform.config;

import java.time.Clock;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.LogoutSuccessHandler;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.util.matcher.AnyRequestMatcher;
import org.springframework.web.servlet.LocaleResolver;

import com.jack.publicform.i18n.Messages;
import com.jack.publicform.security.ApiAwareAccessDeniedHandler;
import com.jack.publicform.security.ApiAwareAuthenticationEntryPoint;
import com.jack.publicform.security.ApiRequestGuardFilter;
import com.jack.publicform.security.ClientInfo;
import com.jack.publicform.security.IpHasher;
import com.jack.publicform.security.RateLimitFilter;
import com.jack.publicform.security.RateLimitService;
import com.jack.publicform.security.RedisRateLimitStore;
import com.jack.publicform.security.RequestIdFilter;
import com.jack.publicform.service.AuditService;

import io.micrometer.core.instrument.MeterRegistry;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    public static final String ADMIN_LOGIN_PATH = "/admin/login";

    private static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self'; font-src 'self'; connect-src 'self'; form-action 'self'; "
            + "frame-ancestors 'none'; base-uri 'self'; object-src 'none'";

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    RateLimitService rateLimitService(Clock clock, PortalProperties properties,
                                      ObjectProvider<RedisConnectionFactory> redisConnections) {
        String store = properties.security().rateLimitStore();
        if (store == null || store.isBlank() || "memory".equalsIgnoreCase(store)) {
            return new RateLimitService(clock);
        }
        if ("redis".equalsIgnoreCase(store)) {
            RedisConnectionFactory factory = redisConnections.getIfAvailable();
            if (factory == null) {
                throw new IllegalStateException("portal.security.rate-limit-store=redis 但没有可用的 Redis 连接配置");
            }
            return new RateLimitService(clock, new RedisRateLimitStore(new StringRedisTemplate(factory)));
        }
        throw new IllegalStateException("不支持的 portal.security.rate-limit-store: " + store);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, PortalProperties properties,
                                            RateLimitService rateLimits, IpHasher ipHasher,
                                            AuditService audit, Messages messages,
                                            LocaleResolver localeResolver,
                                            MeterRegistry meterRegistry) throws Exception {
        PortalProperties.Security sec = properties.security();

        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(sec.cookieSecure()));

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/favicon.svg", "/robots.txt").permitAll()
                        .requestMatchers("/", "/f/**", "/uploads/**", "/error").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers(ADMIN_LOGIN_PATH).permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**", "/actuator/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .csrf(csrf -> {
                    csrf.spa();
                    csrf.csrfTokenRepository(csrfRepository);
                })
                .formLogin(form -> form
                        .loginPage(ADMIN_LOGIN_PATH)
                        .loginProcessingUrl(ADMIN_LOGIN_PATH)
                        .defaultSuccessUrl("/admin", false)
                        .failureUrl(ADMIN_LOGIN_PATH + "?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl(ADMIN_LOGIN_PATH + "?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID")
                        .addLogoutHandler((request, response, authentication) -> {
                            if (authentication != null) {
                                audit.record(authentication.getName(), "LOGOUT", "admin_user", null, null,
                                        ipHasher.hash(ClientInfo.ip(request)));
                            }
                        })
                        .permitAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(
                                new ApiAwareAuthenticationEntryPoint(ADMIN_LOGIN_PATH, messages, localeResolver))
                        .accessDeniedHandler(new ApiAwareAccessDeniedHandler(messages, localeResolver)))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .httpBasic(AbstractHttpConfigurer::disable)
                .headers(headers -> {
                    headers.contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY));
                    headers.referrerPolicy(referrer -> referrer.policy(
                            ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER));
                    headers.permissionsPolicy(permissions -> permissions.policy(
                            "camera=(), microphone=(), geolocation=(), payment=(), usb=()"));
                    headers.frameOptions(frame -> frame.deny());
                    headers.contentTypeOptions(Customizer.withDefaults());
                    if (sec.hstsEnabled()) {
                        headers.httpStrictTransportSecurity(hsts -> hsts
                                .maxAgeInSeconds(31_536_000)
                                .includeSubDomains(true)
                                .preload(true)
                                .requestMatcher(AnyRequestMatcher.INSTANCE));
                    } else {
                        headers.httpStrictTransportSecurity(hsts -> hsts.disable());
                    }
                })
                .addFilterAfter(new RateLimitFilter(rateLimits, properties, ipHasher, messages, localeResolver,
                        meterRegistry), CsrfFilter.class);

        return http.build();
    }

    @Bean
    FilterRegistrationBean<RequestIdFilter> requestIdFilter() {
        FilterRegistrationBean<RequestIdFilter> registration = new FilterRegistrationBean<>(new RequestIdFilter());
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    FilterRegistrationBean<ApiRequestGuardFilter> apiRequestGuardFilter(PortalProperties properties,
                                                                        Messages messages,
                                                                        LocaleResolver localeResolver) {
        FilterRegistrationBean<ApiRequestGuardFilter> registration = new FilterRegistrationBean<>(
                new ApiRequestGuardFilter(properties.security().maxApiBodySize().toBytes(), messages, localeResolver));
        registration.addUrlPatterns("/api/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }
}
