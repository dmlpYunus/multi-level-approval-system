package io.github.dmlpyunus.approvalsystem;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;

/** Modules react to each other's events asynchronously, after the publishing transaction commits. */
@Configuration(proxyBeanMethods = false)
@EnableAsync
class AsyncConfiguration {
}
