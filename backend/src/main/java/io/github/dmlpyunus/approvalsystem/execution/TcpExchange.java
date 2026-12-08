package io.github.dmlpyunus.approvalsystem.execution;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * The exchange simulator over TCP, one connection per question. The protocol is one line each way:
 * {@code NEW|orderId|symbol|side|quantity|price}, answered by {@code FILLED|orderId|executionId} or
 * {@code REJECTED|orderId|reason}; {@code STATUS|orderId}, answered the same way or by {@code UNKNOWN|orderId|...}.
 * See exchange-simulator/ at the root of the repository.
 */
@Component
class TcpExchange implements Exchange {

	private final String host;
	private final int port;
	private final Duration timeout;

	TcpExchange(@Value("${app.exchange.host:localhost}") String host, @Value("${app.exchange.port:9876}") int port,
			@Value("${app.exchange.timeout:3s}") Duration timeout) {
		this.host = host;
		this.port = port;
		this.timeout = timeout;
	}

	@Override
	public String execute(ExchangeOrder order) {
		String[] answer = ask(order.line(), order.orderId());
		return switch (answer[0]) {
			case "FILLED" -> answer[2];
			case "REJECTED" -> throw new ExchangeRejected(answer[2]);
			default -> throw new ExchangeUnavailable(
					"An answer the exchange's protocol does not have: " + String.join("|", answer));
		};
	}

	@Override
	public Optional<String> executionOf(UUID orderId) {
		String[] answer = ask("STATUS|" + orderId, orderId);
		return switch (answer[0]) {
			case "FILLED" -> Optional.of(answer[2]);
			case "REJECTED", "UNKNOWN" -> Optional.empty();
			default -> throw new ExchangeUnavailable(
					"An answer the exchange's protocol does not have: " + String.join("|", answer));
		};
	}

	/** Sends one line and returns the three fields of the answer, which must be about {@code orderId}. */
	private String[] ask(String line, UUID orderId) {
		String answer;
		try (Socket socket = connected();
				Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8);
				BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
			out.write(line + "\n");
			out.flush();
			answer = in.readLine();
		}
		catch (IOException e) {
			throw new ExchangeUnavailable("No answer from the exchange at " + host + ":" + port + ": " + e.getMessage(), e);
		}
		if (answer == null) {
			throw new ExchangeUnavailable("The exchange closed the connection without an answer");
		}
		String[] fields = answer.split("\\|", 3);
		if (fields.length != 3 || !fields[1].equals(orderId.toString())) {
			throw new ExchangeUnavailable("An answer that is not about this order: " + answer);
		}
		return fields;
	}

	private Socket connected() throws IOException {
		Socket socket = new Socket();
		try {
			socket.connect(new InetSocketAddress(host, port), (int) timeout.toMillis());
			socket.setSoTimeout((int) timeout.toMillis());
			return socket;
		}
		catch (IOException e) {
			socket.close();
			throw e;
		}
	}
}
