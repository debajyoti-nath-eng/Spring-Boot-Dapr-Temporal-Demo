package com.example.lending.dapr.notification;

import com.example.lending.dapr.Model.LoanDecisionEvent;
import io.dapr.Topic;
import io.dapr.client.domain.CloudEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * notification-service: subscribes to "loan-decisions" and is triggered by a cron binding.
 * The sidecar calls GET /dapr/subscribe at start-up (served by dapr-sdk-springboot) to learn
 * which topics this app wants, then POSTs each message to the mapped route.
 */
@RestController
@Profile("notification")
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);

    @Topic(name = "loan-decisions", pubsubName = "pubsub")
    @PostMapping("/loan-decisions")
    public void onDecision(@RequestBody CloudEvent<LoanDecisionEvent> event) {
        LoanDecisionEvent d = event.getData();
        log.info("event id={} type={} source={} -> notify {}: loan {} {} ({})",
                event.getId(), event.getType(), event.getSource(),
                d.applicant(), d.loanId(), d.decision(), d.amount());
    }

    /** Input binding: the "reminder-cron" component POSTs here on its schedule. */
    @PostMapping("/reminder-cron")
    public void onCron() {
        log.info("cron binding fired: sending pending-document reminders");
    }
}
