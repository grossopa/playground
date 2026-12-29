package com.jack.publicform.config;

import java.time.Clock;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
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
import com.jack.publicform.security.ClientInfo;
import com.jack.publicform.security.IpHasher;
import com.jack.publicform.security.RateLimitFilter;
import com.jack.publicform.security.RateLimitService;
import com.jack.publicform.security.ApiRequestGuardFilter;
import com.jack.publicform.service.AuditService;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
            + "img-src 'self' data:; font-src 'self'; connect-src 'self'; form-action 'self'; "
            + "frame-ancestors 'none'; base-uri 'self'; object-src 'none'";

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    RateLimitService rateLimitService(Clock clock) {
        return new RateLimitService(clock);
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, PortalProperties properties,
                                            RateLimitService rateLimits, IpHasher ipHasher,
                                            AuditService audit, Messages messages,
                                            LocaleResolver localeResolver) throws Exception {
        PortalProperties.Security sec = properties.security();

        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        csrfRepository.setCookieCustomizer(cookie -> cookie.sameSite("Lax").secure(sec.cookieSecure()));

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/css/**", "/js/**", "/favicon.svg", "/robots.txt").permitAll()
                        .requestMatchers("/", "/f/**", "/uploads/**", "/error").permitAll()
                        .requestMatchers("/admin/login").permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().denyAll())
                .csrf(csrf -> {
                    csrf.spa();
                    csrf.csrfTokenRepository(csrfRepository);
                })
                .formLogin(form -> form
                        .loginPage("/admin/login")
                        .loginProcessingUrl("/admin/login")
                        .defaultSuccessUrl("/admin", false)
                        .failureUrl("/admin/login?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin/login?logout")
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
                                new ApiAwareAuthenticationEntryPoint("/admin/login", messages, localeResolver))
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
                .addFilterAfter(new RateLimitFilter(rateLimits, properties, ipHasher, messages, localeResolver),
                        CsrfFilter.class);

        return http.build();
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
