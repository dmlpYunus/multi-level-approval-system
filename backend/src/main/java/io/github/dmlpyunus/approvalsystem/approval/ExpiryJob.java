package io.github.dmlpyunus.approvalsystem.approval;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * Expires pending requests whose deadline has passed. Safe to run on several instances at once:
 * the version check lets only one of them expire a given request.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnBooleanProperty(name = "app.approval.expiry-job.enabled", matchIfMissing = true)
class ExpiryJob {

	private static final Logger log = LoggerFactory.getLogger(ExpiryJob.class);

	private final ApprovalService approvals;

	ExpiryJob(ApprovalService approvals) {
		this.approvals = approvals;
	}

	@Scheduled(fixedDelayString = "${app.approval.expiry-check-interval:15s}")
	void expireDueRequests() {
		List<RequestId> expired = approvals.expireDue();
		if (!expired.isEmpty()) {
			log.info("Expired {} approval request(s): {}", expired.size(), expired);
		}
	}
}
