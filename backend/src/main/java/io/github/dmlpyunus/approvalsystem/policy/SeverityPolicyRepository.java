package io.github.dmlpyunus.approvalsystem.policy;

import org.springframework.data.jpa.repository.JpaRepository;

interface SeverityPolicyRepository extends JpaRepository<SeverityPolicy, Integer> {
}
