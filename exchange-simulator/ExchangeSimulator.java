import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * A stand-in for a stock exchange, for the demo. It listens on TCP and answers one order per line:
 *
 * <pre>
 * NEW|orderId|symbol|BUY or SELL|quantity|price
 * FILLED|orderId|executionId      or      REJECTED|orderId|reason
 *
 * STATUS|orderId
 * FILLED|orderId|executionId      or      REJECTED|orderId|reason      or      UNKNOWN|orderId|never received
 * </pre>
 *
 * Orders in listed symbols are filled in full at their price; others are rejected. The order id is the client's
 * id for the order: the same id always gets the same answer, so an order sent twice is executed once, and STATUS
 * tells what became of an order whose answer was lost. Settings come from the environment: PORT (9876),
 * LATENCY_MS (50) and FAIL_RATE (0 to 1), the share of answers to new orders that are lost after the order was
 * decided, to show the backend's retries.
 */
public class ExchangeSimulator {

	/** A few of Borsa Istanbul's most traded shares. */
	static final Set<String> LISTED = Set.of("AKBNK", "ARCLK", "ASELS", "BIMAS", "EKGYO", "EREGL", "FROTO", "GARAN",
			"ISCTR", "KCHOL", "KOZAL", "PETKM", "PGSUS", "SAHOL", "SASA", "SISE", "TCELL", "THYAO", "TOASO", "TUPRS",
			"YKBNK");

	static final Pattern ORDER_ID = Pattern.compile("[0-9a-fA-F-]{1,64}");

	static final Map<String, String> answers = new ConcurrentHashMap<>();

	static final AtomicLong executions = new AtomicLong();

	public static void main(String[] args) throws IOException {
		int port = Integer.parseInt(env("PORT", "9876"));
		long latency = Long.parseLong(env("LATENCY_MS", "50"));
		double failRate = Double.parseDouble(env("FAIL_RATE", "0"));
		try (ServerSocket server = new ServerSocket(port)) {
			System.out.printf(Locale.ROOT, "Exchange simulator on port %d, latency %d ms, fail rate %.2f%n", port, latency, failRate);
			while (true) {
				Socket socket = server.accept();
				Thread.ofVirtual().start(() -> serve(socket, latency, failRate));
			}
		}
	}

	static void serve(Socket socket, long latency, double failRate) {
		try (socket;
				BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
				Writer out = new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8)) {
			String line;
			while ((line = in.readLine()) != null) {
				String answer = answer(line);
				Thread.sleep(latency);
				if (line.startsWith("NEW|") && ThreadLocalRandom.current().nextDouble() < failRate) {
					System.out.println("lost   " + answer);
					return;
				}
				System.out.println("answer " + answer);
				out.write(answer + "\n");
				out.flush();
			}
		}
		catch (IOException e) {
			System.out.println("connection ended: " + e.getMessage());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** The answer to one line; an order id seen before gets its first answer again. */
	static String answer(String line) {
		String[] fields = line.split("\\|", -1);
		if (fields.length == 2 && fields[0].equals("STATUS") && ORDER_ID.matcher(fields[1]).matches()) {
			return answers.getOrDefault(fields[1], "UNKNOWN|" + fields[1] + "|never received");
		}
		if (fields.length != 6 || !fields[0].equals("NEW") || !ORDER_ID.matcher(fields[1]).matches()) {
			return "REJECTED|-|malformed order";
		}
		return answers.computeIfAbsent(fields[1], id -> decide(id, fields[2], fields[3], fields[4], fields[5]));
	}

	static String decide(String id, String symbol, String side, String quantity, String price) {
		if (!LISTED.contains(symbol)) {
			return "REJECTED|" + id + "|unknown symbol " + symbol;
		}
		if (!side.equals("BUY") && !side.equals("SELL")) {
			return "REJECTED|" + id + "|unknown side " + side;
		}
		try {
			if (Integer.parseInt(quantity) < 1 || new BigDecimal(price).signum() <= 0) {
				return "REJECTED|" + id + "|quantity and price must be positive";
			}
		}
		catch (NumberFormatException e) {
			return "REJECTED|" + id + "|quantity and price must be numbers";
		}
		return "FILLED|" + id + "|E" + executions.incrementAndGet();
	}

	static String env(String name, String fallback) {
		String value = System.getenv(name);
		return value == null || value.isBlank() ? fallback : value;
	}
}
