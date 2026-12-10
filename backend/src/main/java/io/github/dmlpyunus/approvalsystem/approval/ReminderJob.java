package io.github.dmlpyunus.approvalsystem.approval;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * Reminds the approvers who have not decided, at half and at 90% of a pending request's time. Safe to run on several
 * instances at once: a reminder is marked only where it is not marked yet, so only one of them marks it, and so
 * publishes it, for a given request.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.approval.reminder-job.enabled", matchIfMissing = true)
class ReminderJob {

	private static final Logger log = LoggerFactory.getLogger(ReminderJob.class);

	private final ApprovalService approvals;

	ReminderJob(ApprovalService approvals) {
		this.approvals = approvals;
	}

	@Scheduled(fixedDelayString = "${app.approval.reminder-check-interval:15s}")
	void remindDueRequests() {
		List<RequestId> reminded = approvals.remindDue();
		if (!reminded.isEmpty()) {
			log.info("Reminded the approvers of {} approval request(s): {}", reminded.size(), reminded);
		}
	}
}
