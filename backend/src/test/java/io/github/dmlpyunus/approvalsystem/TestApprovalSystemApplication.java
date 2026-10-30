package io.github.dmlpyunus.approvalsystem;

import org.springframework.boot.SpringApplication;

public class TestApprovalSystemApplication {

	public static void main(String[] args) {
		SpringApplication.from(ApprovalSystemApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
