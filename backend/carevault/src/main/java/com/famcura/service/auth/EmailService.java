package com.famcura.service.auth;

import com.famcura.config.AppProperties;
import com.famcura.entity.OtpPurpose;
import com.famcura.exception.BadRequestException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;

/**
 * Sends branded HTML verification and password-reset OTP emails via SMTP.
 *
 * Security rule: NEVER log plaintext OTP values or SMTP credentials.
 */
@Slf4j
@Service
public class EmailService {

    private final JavaMailSender mailSender;
    private final AppProperties appProperties;
    private final String mailHost;
    private final String mailUsername;

    public EmailService(
            @Autowired(required = false) JavaMailSender mailSender,
            AppProperties appProperties,
            @Value("${spring.mail.host:}") String mailHost,
            @Value("${spring.mail.username:}") String mailUsername
    ) {
        this.mailSender = mailSender;
        this.appProperties = appProperties;
        this.mailHost = mailHost;
        this.mailUsername = mailUsername;
    }

    public boolean isConfigured() {
        return mailSender != null && StringUtils.hasText(mailHost) && StringUtils.hasText(mailUsername);
    }

    public void sendOtpEmail(String recipientEmail, String recipientName, String otp, OtpPurpose purpose, int expiryMinutes) {
        if (!isConfigured()) {
            log.error("SMTP email service is not configured (MAIL_HOST / MAIL_USERNAME missing)");
            throw new BadRequestException(
                    "Email verification service is temporarily unavailable. Please configure SMTP settings and try again."
            );
        }

        String fromAddress = StringUtils.hasText(appProperties.getMail().getFrom())
                ? appProperties.getMail().getFrom().trim()
                : mailUsername.trim();

        boolean isReset = purpose == OtpPurpose.PASSWORD_RESET;
        String subject = isReset
                ? "Reset Your Password – FamCura AI"
                : "Verify Your Email – FamCura AI";
        String heading = isReset ? "Password Reset Request" : "Verify Your Email Address";
        String intro = isReset
                ? "We received a request to reset the password for your FamCura AI account. Use the verification code below to set a new password."
                : "Thank you for creating a FamCura AI account. Enter the verification code below to confirm your email and activate your private family health workspace.";
        String safeName = StringUtils.hasText(recipientName) ? escapeHtml(recipientName.trim()) : "there";

        String html = """
                <!DOCTYPE html>
                <html lang="en">
                <body style="margin:0;padding:24px;background:#f4f7f9;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;color:#0f172a;">
                  <div style="max-width:520px;margin:0 auto;background:#ffffff;border:1px solid #dbe3ec;border-radius:14px;overflow:hidden;">
                    <div style="background:#0f766e;padding:22px 28px;color:#ffffff;">
                      <div style="font-size:20px;font-weight:700;letter-spacing:-0.01em;">FamCura AI</div>
                      <div style="font-size:12px;opacity:0.9;margin-top:2px;">Every Family. Every Health Record. Every Care.</div>
                    </div>
                    <div style="padding:28px;">
                      <h2 style="margin:0 0 10px;font-size:19px;color:#0f172a;">%s</h2>
                      <p style="margin:0 0 16px;font-size:14px;line-height:1.6;color:#475569;">Hi %s,</p>
                      <p style="margin:0 0 22px;font-size:14px;line-height:1.6;color:#475569;">%s</p>
                      <div style="text-align:center;margin:22px 0;padding:18px;background:#f0fdfa;border:1px solid #99f6e4;border-radius:10px;">
                        <div style="font-size:32px;font-weight:800;letter-spacing:10px;color:#0f766e;font-family:'Courier New',monospace;">%s</div>
                        <div style="font-size:12px;color:#475569;margin-top:8px;">Expires in <strong>%d minutes</strong></div>
                      </div>
                      <p style="margin:20px 0 0;font-size:13px;line-height:1.6;color:#64748b;background:#fffbeb;border:1px solid #fde68a;border-radius:8px;padding:12px 14px;">
                        <strong>Security Notice:</strong> Never share this code with anyone. FamCura AI will never ask you for this code by phone or message. If you did not request this, you can safely ignore this email.
                      </p>
                    </div>
                    <div style="padding:14px 28px;background:#f8fafc;border-top:1px solid #e9eef3;font-size:11px;color:#94a3b8;text-align:center;">
                      Sent by FamCura AI · Automated Security Notification
                    </div>
                  </div>
                </body>
                </html>
                """.formatted(heading, safeName, intro, otp, expiryMinutes);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
            helper.setFrom(fromAddress);
            helper.setTo(recipientEmail);
            helper.setSubject(subject);
            helper.setText(html, true);
            mailSender.send(message);
            log.info("Dispatched {} OTP email successfully", purpose);
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send {} OTP email: {}", purpose, ex.getMessage());
            throw new BadRequestException("Could not deliver verification email right now. Please try again later.");
        }
    }

    private String escapeHtml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
