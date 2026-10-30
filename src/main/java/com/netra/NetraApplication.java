package com.netra;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;

/**
 * NETRA (नेत्र) – Personal AI Assistant
 * Main Spring Boot entry point.
 */
@SpringBootApplication
public class NetraApplication {

    public static void main(String[] args) {
        System.setProperty("java.awt.headless", "false");
        new SpringApplicationBuilder(NetraApplication.class)
                .headless(false)
                .run(args);
    }
}
