package io.siggi.http;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Each request on a keep-alive connection gets its own client address:
 * one request's X-Forwarded-For must not carry over to the next.
 */
class ForwardedForKeepAliveTest {

	private ServerSocket serverSocket;
	private HTTPServer server;
	private Socket socket;
	private DataInputStream in;

	@BeforeEach
	void setUp() throws IOException {
		// loopback, where the test client connects from, is a trusted proxy by default
		server = new HTTPServerBuilder().build();
		server.getResponderRegistry(null).register("/ip", request -> request.response.send(request.getIPAddress()));
		serverSocket = new ServerSocket(0);
		Thread acceptor = new Thread(() -> {
			while (!serverSocket.isClosed()) {
				try {
					server.handle(serverSocket.accept());
				} catch (IOException e) {
				}
			}
		});
		acceptor.setDaemon(true);
		acceptor.start();
		socket = new Socket("127.0.0.1", serverSocket.getLocalPort());
		socket.setSoTimeout(5000);
		in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
	}

	@AfterEach
	void tearDown() throws IOException {
		socket.close();
		serverSocket.close();
	}

	/**
	 * Sends a request on the shared keep-alive connection and returns the
	 * client address the server saw.
	 */
	private String ip(String forwardedFor) throws IOException {
		String header = forwardedFor == null ? "" : "X-Forwarded-For: " + forwardedFor + "\r\n";
		socket.getOutputStream().write(("GET /ip HTTP/1.1\r\nHost: x\r\n" + header + "\r\n").getBytes(StandardCharsets.UTF_8));
		StringBuilder head = new StringBuilder();
		while (head.indexOf("\r\n\r\n") == -1) {
			int c = in.read();
			if (c == -1) {
				throw new IOException("Connection closed in the response headers");
			}
			head.append((char) c);
		}
		int contentLength = -1;
		for (String line : head.toString().split("\r\n")) {
			if (line.regionMatches(true, 0, "Content-Length:", 0, 15)) {
				contentLength = Integer.parseInt(line.substring(15).trim());
			}
		}
		byte[] body = new byte[contentLength];
		in.readFully(body);
		return new String(body, StandardCharsets.UTF_8);
	}

	@Test
	void forwardedForAppliesToItsOwnRequest() throws IOException {
		assertEquals("203.0.113.5", ip("203.0.113.5"));
		assertEquals("203.0.113.6", ip("203.0.113.6"));
	}

	@Test
	void requestWithoutForwardedForGetsThePeerAddress() throws IOException {
		assertEquals("203.0.113.5", ip("203.0.113.5"));
		assertEquals("127.0.0.1", ip(null));
	}

	@Test
	void unparseableForwardedForGetsThePeerAddress() throws IOException {
		assertEquals("203.0.113.5", ip("203.0.113.5"));
		assertEquals("127.0.0.1", ip("unknown"));
	}

	@Test
	void untrustedProxyMidConnectionGetsThePeerAddress() throws IOException {
		assertEquals("203.0.113.5", ip("203.0.113.5"));
		server.clearTrustedIPs();
		assertEquals("127.0.0.1", ip("203.0.113.5"));
	}
}
