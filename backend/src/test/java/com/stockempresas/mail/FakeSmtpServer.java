package com.stockempresas.mail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/** A mail server on a random port that fails on demand and counts what reaches it. */
final class FakeSmtpServer implements AutoCloseable {

	/** As the answer to a command: close the connection instead. */
	static final String HANG_UP = "";

	private final ServerSocket server;
	private final AtomicInteger connections = new AtomicInteger();
	private final AtomicInteger delivered = new AtomicInteger();
	private final AtomicInteger connectionsToDrop = new AtomicInteger();
	private final Map<String, String> answers = new ConcurrentHashMap<>();
	private final List<String> received = new CopyOnWriteArrayList<>();
	private volatile boolean rejectingRecipients;
	private volatile Duration nextAcceptanceDelay = Duration.ZERO;

	FakeSmtpServer() throws IOException {
		server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		Thread.ofVirtual().start(this::accept);
	}

	int port() {
		return server.getLocalPort();
	}

	/** The next connections are closed before the greeting, as a server that is down would. */
	void drop(int connections) {
		connectionsToDrop.set(connections);
	}

	/** Answers every recipient with a permanent error that repeats the address, as real servers do. */
	void rejectRecipients() {
		rejectingRecipients = true;
	}

	void acceptRecipients() {
		rejectingRecipients = false;
	}

	/** Takes the next mail but says so late, as a busy server would. The ones after it are answered at once. */
	void delayNextAcceptance(Duration delay) {
		nextAcceptanceDelay = delay;
	}

	/**
	 * Replaces the reply to a command: EHLO, AUTH, RCPT, DATA, or END for the one after the content.
	 */
	void answer(String command, String reply) {
		answers.put(command, reply);
	}

	void answerAsUsual() {
		answers.clear();
	}

	/** Every line the clients sent. */
	List<String> received() {
		return received;
	}

	int connections() {
		return connections.get();
	}

	int delivered() {
		return delivered.get();
	}

	private void accept() {
		while (!server.isClosed()) {
			try (Socket socket = server.accept()) {
				connections.incrementAndGet();
				if (connectionsToDrop.getAndUpdate(left -> Math.max(0, left - 1)) == 0) {
					talk(socket);
				}
			}
			catch (IOException ex) {
				// The test closed the server or the client left: there is nothing to answer.
			}
		}
	}

	private void talk(Socket socket) throws IOException {
		var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
		var out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.US_ASCII);
		reply(out, "220 fake");
		for (String line = in.readLine(); line != null; line = in.readLine()) {
			received.add(line);
			String command = line.split(" ", 2)[0];
			if (command.equals("RCPT") && rejectingRecipients) {
				reply(out, "550 5.1.1 unknown recipient " + line.substring(line.indexOf('<')));
			}
			else if (command.equals("DATA")) {
				String answer = answers.getOrDefault("DATA", "354 go on");
				reply(out, answer);
				if (answer.startsWith("354")) {
					readContent(in, out);
				}
			}
			else if (command.equals("QUIT")) {
				reply(out, "221 bye");
				return;
			}
			else {
				String answer = answers.getOrDefault(command, "250 ok");
				if (answer.equals(HANG_UP)) {
					return;
				}
				reply(out, answer);
			}
		}
	}

	private void readContent(BufferedReader in, PrintWriter out) throws IOException {
		while (!".".equals(in.readLine())) {
			// The content does not matter here.
		}
		String answer = answers.getOrDefault("END", "250 accepted");
		if (answer.startsWith("250")) {
			delivered.incrementAndGet();
			Duration delay = nextAcceptanceDelay;
			nextAcceptanceDelay = Duration.ZERO;
			LockSupport.parkNanos(delay.toNanos());
		}
		reply(out, answer);
	}

	private static void reply(PrintWriter out, String line) {
		out.print(line + "\r\n");
		out.flush();
	}

	@Override
	public void close() throws IOException {
		server.close();
	}

}
