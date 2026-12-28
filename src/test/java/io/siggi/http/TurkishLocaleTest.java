package io.siggi.http;

import io.siggi.http.registry.HTTPResponderRegistry;
import io.siggi.http.util.CaseInsensitiveHashMap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Case-insensitive matching must not depend on the default locale. Under a
 * Turkish locale, "I".toLowerCase() is a dotless ı, not "i".
 */
class TurkishLocaleTest {

	private Locale originalLocale;

	@BeforeEach
	void setUp() {
		originalLocale = Locale.getDefault();
		Locale.setDefault(new Locale("tr", "TR"));
	}

	@AfterEach
	void tearDown() {
		Locale.setDefault(originalLocale);
	}

	@Test
	void caseInsensitiveHashMapMatchesI() {
		CaseInsensitiveHashMap<String> map = new CaseInsensitiveHashMap<>();
		map.put("X-REQUEST-ID", "1");
		assertEquals("1", map.get("x-request-id"));
	}

	@Test
	void virtualHostMatchesI() {
		HTTPServer server = new HTTPServerBuilder().build();
		HTTPResponderRegistry registry = new HTTPResponderRegistry();
		server.setResponderRegistry("items.example", registry);
		assertSame(registry, server.getResponderRegistry("ITEMS.EXAMPLE"));
	}

	@Test
	void uppercaseMultipartContentTypeIsParsed() throws IOException {
		HTTPServer server = new HTTPServerBuilder().build();
		server.getResponderRegistry(null).register("/form", request -> request.response.send("field=" + request.post().get("field")));
		try (ServerSocket serverSocket = new ServerSocket(0)) {
			Thread acceptor = new Thread(() -> {
				try {
					server.handle(serverSocket.accept());
				} catch (IOException e) {
				}
			});
			acceptor.setDaemon(true);
			acceptor.start();
			String body = "--b\r\nContent-Disposition: form-data; name=\"field\"\r\n\r\nvalue\r\n--b--\r\n";
			String request = "POST /form HTTP/1.1\r\nHost: x\r\nConnection: close\r\n"
					+ "Content-Type: MULTIPART/FORM-DATA; BOUNDARY=b\r\n"
					+ "Content-Length: " + body.length() + "\r\n\r\n" + body;
			try (Socket socket = new Socket("127.0.0.1", serverSocket.getLocalPort())) {
				socket.setSoTimeout(5000);
				socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
				ByteArrayOutputStream received = new ByteArrayOutputStream();
				byte[] buffer = new byte[8192];
				int amount;
				while ((amount = socket.getInputStream().read(buffer)) != -1) {
					received.write(buffer, 0, amount);
				}
				String response = new String(received.toByteArray(), StandardCharsets.UTF_8);
				assertTrue(response.endsWith("field=value"), response);
			}
		}
	}
}
