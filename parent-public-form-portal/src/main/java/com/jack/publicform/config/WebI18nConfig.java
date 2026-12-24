package com.jack.publicform.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.i18n.LocaleChangeInterceptor;

import com.jack.publicform.i18n.PortalLocaleResolver;

@Configuration
public class WebI18nConfig implements WebMvcConfigurer {

    @Bean
    public LocaleResolver localeResolver(PortalProperties properties) {
        return new PortalLocaleResolver(properties.security().cookieSecure());
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        LocaleChangeInterceptor interceptor = new LocaleChangeInterceptor();
        interceptor.setParamName("lang");
        interceptor.setIgnoreInvalidLocale(true);
        registry.addInterceptor(interceptor).addPathPatterns("/**");
    }
}
