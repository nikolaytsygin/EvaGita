package com.eva.evagita.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.net.URI;

@Component
public class EmailVerificationMail {

    private final ObjectProvider<JavaMailSender> mailSender;
    private final String from;
    private final String displayName;
    private final String publicUrl;

    public EmailVerificationMail(ObjectProvider<JavaMailSender> mailSender,
            @Value("${app.email-verification.from:}") String from,
            @Value("${app.email-verification.sender-name:EvaGita}") String displayName,
            @Value("${app.email-verification.public-url:}") String publicUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.displayName = displayName;
        this.publicUrl = publicUrl;
    }

    public void send(String email, String token) {
        sendLink(email, "/verify-email", token, "Подтверждение адреса EvaGita",
                "Откройте ссылку и подтвердите адрес: ");
    }

    public void sendRecovery(String email, String token) {
        sendLink(email, "/reset-password", token, "Восстановление доступа к EvaGita",
                "Ссылка для смены пароля действует 30 минут: ");
    }

    private void sendLink(String email, String path, String token, String subject, String text) {
        sendLink(email, path, token, subject, text, null);
    }

    public void deliver(String type, String email, String token, java.util.UUID eventId) {
        switch (type) {
            case "TASK_INVITATION" -> sendLink(email, "/tasks", null, "Приглашение к задаче EvaGita",
                    "Вас пригласили к задаче в EvaGita. Войдите в свой подтверждённый аккаунт и откройте раздел «Со мной поделились», чтобы принять или отклонить приглашение: ", eventId);
            case "TASK_REVOKED" -> sendLink(email, "/tasks", null, "Доступ к задаче EvaGita отозван",
                    "Владелец исключил вас из общей задачи. Доступ к ней закрыт. Ваши личные задачи не изменились: ", eventId);
            case "RECOVERY" -> sendLink(email, "/reset-password", token, "Восстановление доступа к EvaGita",
                    "Ссылка для смены пароля действует 30 минут: ", eventId);
            case "VERIFICATION" -> sendLink(email, "/verify-email", token, "Подтверждение адреса EvaGita",
                    "Откройте ссылку и подтвердите адрес: ", eventId);
            default -> throw new IllegalArgumentException("Unsupported email type");
        }
    }

    private void sendLink(String email, String path, String token, String subject, String text, java.util.UUID eventId) {
        JavaMailSender sender = mailSender.getIfAvailable();
        URI base = URI.create(publicUrl);
        if (sender == null || from.isBlank() || base.getHost() == null
                || !"https".equalsIgnoreCase(base.getScheme())
                || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null
                || (base.getPath() != null && !base.getPath().isEmpty() && !"/".equals(base.getPath()))) {
            throw new IllegalStateException("Email verification transport unavailable");
        }

        var message = eventId == null ? sender.createMimeMessage() :
                new jakarta.mail.internet.MimeMessage((jakarta.mail.Session) null) {
                    @Override protected void updateMessageID() throws jakarta.mail.MessagingException {
                        setHeader("Message-ID", "<" + eventId + "@evagita.ru>");
                    }
                };
        try {
            var helper = new org.springframework.mail.javamail.MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from, displayName);
            helper.setTo(email);
            helper.setSubject(subject);
            helper.setText(text + base.resolve(path) + (token == null ? "" : "#" + token));
            sender.send(message);
        } catch (jakarta.mail.MessagingException | java.io.UnsupportedEncodingException failure) {
            throw new IllegalStateException("Email verification transport unavailable");
        }
    }
}
