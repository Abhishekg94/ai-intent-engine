package com.example.nlapi;

import com.example.nlapi.config.NlApiProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(NlApiProperties.class)
public class NlApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(NlApiApplication.class, args);
    }
}
