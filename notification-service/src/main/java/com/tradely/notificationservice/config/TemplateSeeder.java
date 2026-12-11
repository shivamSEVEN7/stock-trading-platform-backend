package com.tradely.notificationservice.config;

import com.tradely.notificationservice.entity.NotificationTemplate;
import com.tradely.notificationservice.entity.NotificationTemplateId;
import com.tradely.notificationservice.repository.NotificationTemplateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("dev")
@RequiredArgsConstructor
@Slf4j
public class TemplateSeeder implements CommandLineRunner {

    private final NotificationTemplateRepository templateRepository;

    @Override
    public void run(String... args) {
        seedTemplates();
    }

    private void seedTemplates() {
        // SECURITY templates
        upsertTemplate("USER_REGISTERED", "EMAIL",
                "Welcome to Tradely!",
                "Hi {{firstName}},\n\nWelcome to Tradely! Your account has been created successfully.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("USER_REGISTERED", "INAPP",
                "Welcome to Tradely!",
                "Welcome to Tradely! Your account has been created successfully.");

        // SECURITY - password change
        upsertTemplate("USER_PASSWORD_CHANGED", "EMAIL",
                "Your password was changed",
                "Hi {{firstName}},\n\nYour password was successfully changed on {{timestamp}}.\nIf this wasn't you, please contact support immediately.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("USER_PASSWORD_CHANGED", "INAPP",
                "Password Changed",
                "Your password was changed on {{timestamp}}.");

        // SECURITY - login alert
        upsertTemplate("USER_LOGGED_IN", "EMAIL",
                "New login detected",
                "Hi {{firstName}},\n\nA new login was detected from {{device}} at {{ip}} on {{timestamp}}.\nIf this wasn't you, please secure your account.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("USER_LOGGED_IN", "INAPP",
                "New Login Detected",
                "New login from {{device}} at {{ip}} on {{timestamp}}.");

        // SECURITY - user updated
        upsertTemplate("USER_UPDATED", "EMAIL",
                "Your account was updated",
                "Hi {{firstName}},\n\nYour account details were updated on {{timestamp}}.\nIf this wasn't you, please contact support immediately.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("USER_UPDATED", "INAPP",
                "Account Updated",
                "Your account was updated on {{timestamp}}.");

        // SECURITY - user deleted
        upsertTemplate("USER_DELETED", "EMAIL",
                "Account Deleted",
                "Hi {{firstName}},\n\nYour account was deleted on {{timestamp}}.\nIf this wasn't you, please contact support immediately.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("USER_DELETED", "INAPP",
                "Account Deleted",
                "Your account was deleted on {{timestamp}}.");

        // TRANSACTIONAL - order execution
        upsertTemplate("ORDER_EXECUTED", "EMAIL",
                "Order Executed: {{symbol}}",
                "Hi {{firstName}},\n\nYour order has been executed:\n\nSymbol: {{symbol}}\nQuantity: {{qty}}\nPrice: {{price}}\nSide: {{side}}\n\nOrder ID: {{orderId}}\nTimestamp: {{timestamp}}\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("ORDER_EXECUTED", "INAPP",
                "Order Executed: {{symbol}}",
                "{{qty}} {{side}} {{symbol}} @ {{price}}");

        upsertTemplate("ORDER_REJECTED", "EMAIL",
                "Order Rejected: {{symbol}}",
                "Hi {{firstName}},\n\nYour order was rejected:\n\nSymbol: {{symbol}}\nQuantity: {{qty}}\nPrice: {{price}}\nReason: {{reason}}\n\nOrder ID: {{orderId}}\nTimestamp: {{timestamp}}\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("ORDER_REJECTED", "INAPP",
                "Order Rejected: {{symbol}}",
                "{{symbol}} {{side}} rejected: {{reason}}");

        // TRANSACTIONAL - deposits/withdrawals
        upsertTemplate("DEPOSIT_RECEIVED", "EMAIL",
                "Deposit Received",
                "Hi {{firstName}},\n\nA deposit of {{amount}} {{currency}} has been credited to your account.\n\nTransaction ID: {{transactionId}}\nTimestamp: {{timestamp}}\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("DEPOSIT_RECEIVED", "INAPP",
                "Deposit Received",
                "{{amount}} {{currency}} deposited");

        upsertTemplate("WITHDRAWAL_PROCESSED", "EMAIL",
                "Withdrawal Processed",
                "Hi {{firstName}},\n\nYour withdrawal of {{amount}} {{currency}} has been processed.\n\nTransaction ID: {{transactionId}}\nTimestamp: {{timestamp}}\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("WITHDRAWAL_PROCESSED", "INAPP",
                "Withdrawal Processed",
                "{{amount}} {{currency}} withdrawn");

        // ALERT - price alerts
        upsertTemplate("PRICE_ALERT", "EMAIL",
                "Price Alert: {{symbol}}",
                "Hi {{firstName}},\n\n{{symbol}} has reached your target price of {{targetPrice}}.\n\nCurrent Price: {{currentPrice}}\nCondition: {{condition}}\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("PRICE_ALERT", "INAPP",
                "Price Alert: {{symbol}}",
                "{{symbol}} hit {{targetPrice}} ({{condition}})");

        // PROMOTIONAL
        upsertTemplate("WEEKLY_DIGEST", "EMAIL",
                "Your Weekly Tradely Digest",
                "Hi {{firstName}},\n\nHere's your weekly summary:\n\nTotal Trades: {{tradeCount}}\nP&L: {{pnl}}\nTop Performer: {{topSymbol}}\n\nView full report in the app.\n\nBest regards,\nThe Tradely Team");

        upsertTemplate("WEEKLY_DIGEST", "INAPP",
                "Weekly Digest Available",
                "Your weekly summary is ready. Trades: {{tradeCount}}, P&L: {{pnl}}");

        log.info("Seeded {} notification templates", templateRepository.count());
    }

    private void upsertTemplate(String type, String channel, String subject, String body) {
        NotificationTemplateId id = new NotificationTemplateId(type, channel);
        if (!templateRepository.existsById(id)) {
            NotificationTemplate template = NotificationTemplate.builder()
                    .type(type)
                    .channel(channel)
                    .subject(subject)
                    .body(body)
                    .isActive(true)
                    .build();
            templateRepository.save(template);
            log.debug("Created template: {}/{}", type, channel);
        }
    }
}