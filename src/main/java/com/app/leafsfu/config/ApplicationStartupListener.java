package com.app.leafsfu.config;

import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class ApplicationStartupListener {

    @PostConstruct
    public void onApplicationStarting() {
        System.out.println("Leaf SFU application is starting...");
    }

    @EventListener
    public void onApplicationReady(ApplicationReadyEvent event) {
        System.out.println("Leaf SFU application started successfully.");
    }
}
