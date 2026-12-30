package com.jack.publicform;

import java.time.Clock;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.jack.publicform.service.RandomCodes;
import com.jack.publicform.service.SubmissionReferenceGenerator;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class PublicFormPortalApplication {

    public static void main(String[] args) {
        SpringApplication.run(PublicFormPortalApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    SubmissionReferenceGenerator submissionReferenceGenerator() {
        return RandomCodes::reference;
    }
}
