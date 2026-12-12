package com.ifride.core.shared.services.impl;

import com.ifride.core.shared.services.EmailService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.log4j.Log4j2;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.ses.SesClient;
import software.amazon.awssdk.services.ses.model.*;

@Service
@Log4j2
@RequiredArgsConstructor
@Profile("!it")
public class AwsEmailService implements EmailService {

    private final EmailTemplateRenderer renderer;
    private final SesClient emailClient;

    @Value("${aws.ses.email}")
    private String from;
    @Value("${frontend.url}")
    private String cloudfrontUrl;

    @Override
    public void sendEmailVerificationEmail(String to, String token) {
        String url = cloudfrontUrl + "/v1/auth/verify-email?token=" + token;

        String html = renderer.render("verify-email",
                Map.of("verificationUrl", url));

        sendHtmlEmail(to, "Confirme sua conta no IF Ride", html);
    }

    @Override
    public void sendPasswordChangeEmail(String to, String token) {
        String resetUrl = cloudfrontUrl + "/v1/auth/reset-password-email?token=" + token;

        String htmlBody = renderer.render("reset-password-email",
                Map.of("resetUrl", resetUrl));

        sendHtmlEmail(to, "Redefinição de Senha — IF Ride", htmlBody);
    }

    @Override
    public void sendHtmlEmail(String to, String subject, String htmlContent) {
        try {
            SendEmailRequest request = SendEmailRequest.builder()
                    .destination(Destination.builder().toAddresses(to).build())
                    .message(Message.builder()
                            .subject(Content.builder().data(subject).build())
                            .body(Body.builder().html(Content.builder().data(htmlContent).build()).build())
                            .build())
                    .source(from)
                    .build();

            emailClient.sendEmail(request);
            log.info("E-mail de verificação enviado com sucesso para: {}", to);
        } catch (SesException e) {
            log.error("Falha ao enviar e-mail via SES: {}", e.awsErrorDetails().errorMessage());
            throw new RuntimeException("Erro ao processar envio de e-mail acadêmico.");
        }
    }

    @Override
    public void sendRideCancelledEmail(String to, String origin, String destination) {
        String subject = "Carona Cancelada — IF Ride";

        String htmlBody = renderer.render("ride-cancelled", Map.of(
                "origin", origin,
                "destination", destination
        ));

        sendHtmlEmail(to, subject, htmlBody);
    }
}
