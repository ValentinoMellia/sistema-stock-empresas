package com.stockempresas.mail;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/** A mail server on a random port that fails on demand and counts what reaches it. */
final class FakeSmtpServer implements AutoCloseable {

	private final ServerSocket server;
	private final AtomicInteger connections = new AtomicInteger();
	private final AtomicInteger delivered = new AtomicInteger();
	private final AtomicInteger connectionsToDrop = new AtomicInteger();
	private volatile boolean rejectingRecipients;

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
			if (line.startsWith("RCPT") && rejectingRecipients) {
				reply(out, "550 5.1.1 unknown recipient " + line.substring(line.indexOf('<')));
			}
			else if (line.equals("DATA")) {
				reply(out, "354 go on");
				while (!".".equals(in.readLine())) {
					// The content does not matter here.
				}
				delivered.incrementAndGet();
				reply(out, "250 accepted");
			}
			else if (line.equals("QUIT")) {
				reply(out, "221 bye");
				return;
			}
			else {
				reply(out, "250 ok");
			}
		}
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
