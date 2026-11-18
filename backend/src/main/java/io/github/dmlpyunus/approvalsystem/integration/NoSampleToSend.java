package io.github.dmlpyunus.approvalsystem.integration;

/**
 * Thrown when an admin asks for a sample request and neither demo system can send one: each is closed, the person its
 * samples are for is closed, or the gate refused its sample.
 */
public class NoSampleToSend extends RuntimeException {

	NoSampleToSend() {
		super("Neither demo system can send a sample request: each is closed, the person its samples are for is "
				+ "closed, or its sample was refused");
	}
}
