package com.finguard.auth;

import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
class ResetMailer {
    private static final Logger LOG = LoggerFactory.getLogger(ResetMailer.class);

    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 2, 30, TimeUnit.SECONDS,
        new java.util.concurrent.ArrayBlockingQueue<>(32));
    private final JavaMailSender sender;
    private final String origin;
    private final String from;

    ResetMailer(JavaMailSender sender, @Value("${finguard.auth.public-origin}") String origin,
                @Value("${finguard.auth.mail-from}") String from) {
        this.sender = sender;
        this.origin = origin;
        this.from = from;
    }

    void deliver(IdentityService.ResetDelivery delivery) {
        try {
            executor.execute(() -> {
                var message = new SimpleMailMessage();
                message.setFrom(from);
                message.setTo(delivery.email());
                message.setSubject("Reset your FinGuard AI password");
                message.setText("Open this single-use link within 20 minutes:\n"
                    + origin + "/reset-password#token=" + delivery.token()
                    + "\nIf you did not request a reset, you can ignore this message.");
                try {
                    sender.send(message);
                } catch (MailException failed) {
                    LOG.warn("Password reset delivery failed");
                }
            });
        } catch (RejectedExecutionException full) {
            LOG.warn("Password reset delivery queue unavailable");
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
