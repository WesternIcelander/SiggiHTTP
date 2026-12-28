package io.siggi.http;

import io.siggi.http.defaultresponders.DefaultResponder;
import io.siggi.http.iphelper.IP;
import io.siggi.http.registry.HTTPResponderRegistry;
import io.siggi.http.session.Sessions;
import io.siggi.http.util.CloudFlare;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Predicate;

public final class HTTPServer {

	private static final String version;
	private static final boolean snapshot;

	static {
		String ver = "UNKNOWN";
		boolean snap = false;
		try {
			InputStream pomProps = HTTPServer.class.getResourceAsStream("/META-INF/maven/io.siggi/SiggiHTTP/pom.properties");
			Properties props = new Properties();
			props.load(pomProps);
			ver = props.getProperty("version");
		} catch (Exception e) {
			// unable to determine version! :o
		}
		if (ver.endsWith("-SNAPSHOT")) {
			ver = ver.substring(0, ver.length() - 9);
			snap = true;
		}
		version = ver;
		snapshot = snap;
	}

	/**
	 * Get the SiggiHTTP version.
	 *
	 * @return server version
	 */
	public static String getVersion() {
		return version;
	}

	/**
	 * See if this is a snapshot version of SiggiHTTP.
	 *
	 * @return
	 */
	public static boolean isSnapshot() {
		return snapshot;
	}

	HTTPServer(Sessions sessions, String sessionCookieName, File tmpDir, Executor executor) {
		this.port = -1;
		startedProcessing = true;
		if (sessions != null) {
			this.sessions = sessions;
		}
		if (sessionCookieName != null) {
			this.sessionCookieName = sessionCookieName;
		}
		this.tmpDir = tmpDir;
		this.executor = executor;
		addDefaultTrustedIPs();
	}

	/**
	 * Handle the socket. This method will start a new Thread.
	 *
	 * @param socket The Socket to use
	 * @throws java.io.UncheckedIOException if something goes wrong
	 */
	public void handle(Socket socket) {
		handle(socket, null);
	}

	/**
	 * Handle the socket, you are able to pass an InputStream containing bytes
	 * you already read from the socket to, for example, determine the protocol
	 * used on the connection, and since you determined that it's HTTP, you pass
	 * it here.
	 *
	 * @param socket The Socket to use
	 * @param preRead The InputStream containing bytes you already read
	 * @throws java.io.UncheckedIOException if something goes wrong
	 */
	public void handle(Socket socket, InputStream preRead) {
		if (!startedProcessing) {
			startedProcessing = true;
		}
		try {
			new HTTPHandler(this, socket, preRead, executor).start();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/**
	 * Creates an <code>HTTPServer</code> and binds it to the specified port.
	 *
	 * @param port the port to listen on
	 * @throws IOException if something goes wrong creating the socket
	 */
	@Deprecated
	public HTTPServer(int port) throws IOException {
		this.port = port;
		serverSocket = new ServerSocket(port);
		this.tmpDir = new File(System.getProperty("java.io.tmpdir"));
		this.executor = null;
		addDefaultTrustedIPs();
	}

	/**
	 * Creates an <code>HTTPServer</code> and binds it to the specified local
	 * port number, with the specified backlog.
	 *
	 * @param port the port to listen on
	 * @param backlog the backlog for the socket
	 * @throws IOException if something goes wrong creating the socket
	 */
	@Deprecated
	public HTTPServer(int port, int backlog) throws IOException {
		this.port = port;
		serverSocket = new ServerSocket(port, backlog);
		this.tmpDir = new File(System.getProperty("java.io.tmpdir"));
		this.executor = null;
		addDefaultTrustedIPs();
	}

	/**
	 * Creates an <code>HTTPServer</code> with the specified port, listen
	 * backlog, and local IP address to bind to.
	 *
	 * @param port the port to listen on
	 * @param backlog the backlog for the socket
	 * @param bindAddr the address to bind to
	 * @throws IOException if something goes wrong creating the socket
	 */
	@Deprecated
	public HTTPServer(int port, int backlog, InetAddress bindAddr) throws IOException {
		this.port = port;
		serverSocket = new ServerSocket(port, backlog, bindAddr);
		this.tmpDir = new File(System.getProperty("java.io.tmpdir"));
		this.executor = null;
		addDefaultTrustedIPs();
	}

	/**
	 * Creates an <code>HTTPServer</code> that will use the specified
	 * <code>ServerSocket</code> for incoming connections. This is useful for
	 * accepting HTTP connections using SSL, since HTTPServer doesn't have the
	 * ability to create SSL sockets by itself.
	 *
	 * @param serverSocket the ServerSocket to accept connections on
	 * @throws IOException if something goes wrong creating the socket
	 */
	@Deprecated
	public HTTPServer(ServerSocket serverSocket) throws IOException {
		int p = serverSocket.getLocalPort();
		if (p == -1) {
			throw new IOException("Bind ServerSocket before using HTTPServer!");
		}
		this.port = p;
		this.serverSocket = serverSocket;
		this.tmpDir = new File(System.getProperty("java.io.tmpdir"));
		this.executor = null;
		addDefaultTrustedIPs();
	}

	/**
	 * Starts the listener thread.
	 */
	@Deprecated
	public void listen() {
		if (port == -1) {
			throw new IllegalStateException("This server was started without a ServerSocket.");
		}
		if (!listening) {
			listening = true;
			startedProcessing = true;
			new Thread(() -> {
				while (!killed) {
					try {
						new HTTPHandler(HTTPServer.this, serverSocket.accept(), serverSocket, executor).start();
					} catch (IOException ioe) {
					}
				}
			}, "HTTPServer-SocketAcceptor").start();
		}
	}

	/**
	 * Adds an extra ServerSocket to accept connections from.
	 *
	 * @param extraSocket
	 */
	@Deprecated
	public void listen(ServerSocket extraSocket) {
		if (serverSockets.contains(extraSocket)) {
			return;
		}
		if (killed) {
			return;
		}
		serverSockets.add(extraSocket);
		startedProcessing = true;
		new Thread(() -> {
			while (!killed) {
				try {
					new HTTPHandler(HTTPServer.this, extraSocket.accept(), extraSocket, executor).start();
				} catch (IOException ioe) {
				}
			}
		}, "HTTPServer-SecondaryAcceptor").start();
	}

	/**
	 * Kills HTTP Server
	 */
	@Deprecated
	public void kill() {
		if (killed) {
			return;
		}
		killed = true;
		try {
			serverSocket.close();
		} catch (Exception e) {
		}
		for (ServerSocket server : serverSockets) {
			try {
				server.close();
			} catch (Exception e) {
			}
		}
	}
	@Deprecated
	private boolean killed = false;
	/**
	 * The port that this HTTPServer is running on
	 */
	@Deprecated
	public final int port;
	@Deprecated
	private ServerSocket serverSocket;
	@Deprecated
	private final ArrayList<ServerSocket> serverSockets = new ArrayList<>();
	@Deprecated
	private boolean listening = false;
	@Deprecated
	private boolean startedProcessing = false;

	HTTPResponder respond404 = null;

	String serverName = "SiggiHTTP";

	/**
	 * Changes the server name in the Server response header.
	 *
	 * @param serverName the new server name
	 */
	public void setServerName(String serverName) {
		this.serverName = serverName;
	}

	String getServerSignature(String host) {
		return "SiggiHTTP " + getVersion() + (isSnapshot() ? " (snapshot)" : "") + ", an HTTP server by Siggi - made with &hearts; on Planet Earth!";
	}

	/**
	 * The <code>HTTPResponder</code> registration records. Register
	 * <code>HTTPResponder</code>s into the virtual file system here. If you're
	 * running multiple websites, create a new HTTPResponderRegistry object, and
	 * use setResponderRegistry to use a specific registry for a specific
	 * hostname.
	 */
	public final HTTPResponderRegistry responderRegistry = new HTTPResponderRegistry();
	private final Map<String, HTTPResponderRegistry> responderRegistryMap = new HashMap<>();

	/**
	 * This will return the responder registry for the specified host name.
	 *
	 * @param hostname
	 * @return
	 */
	public final HTTPResponderRegistry getResponderRegistry(String hostname) {
		if (hostname == null) {
			return responderRegistry;
		}
		if (hostname.endsWith(":" + port)) {
			hostname = hostname.substring(0, hostname.lastIndexOf(":"));
		}
		HTTPResponderRegistry httprr = responderRegistryMap.get(hostname.toLowerCase(Locale.ROOT));
		if (httprr == null) {
			httprr = responderRegistry;
		}
		return httprr;
	}

	/**
	 * This will point the specified hostname to the specified registry.
	 *
	 * @param hostname the hostname to set the registry for
	 * @param registry the registry to set for the hostname
	 */
	public final void setResponderRegistry(String hostname, HTTPResponderRegistry registry) {
		if (hostname == null || registry == null) {
			throw new NullPointerException();
		}
		if (hostname.endsWith(":" + port)) {
			hostname = hostname.substring(0, hostname.lastIndexOf(":"));
		}
		if (registry == responderRegistry) {
			responderRegistryMap.remove(hostname.toLowerCase(Locale.ROOT));
		} else {
			responderRegistryMap.put(hostname.toLowerCase(Locale.ROOT), registry);
		}
	}

	/**
	 * Sets the responder when other responders throw a 404 error. (Not Found)
	 *
	 * @param responder set the default 404 responder
	 */
	public void set404Responder(HTTPResponder responder) {
		respond404 = responder;
	}
	private final Map<String, String> mimeTypes = new HashMap<>();
	{
		// common file extensions and their mime types
		mimeTypes.put("html", "text/html; charset=utf-8");
		mimeTypes.put("htm", "text/html; charset=utf-8");
		mimeTypes.put("txt", "text/plain; charset=utf-8");
		mimeTypes.put("js", "text/javascript; charset=utf-8");
		mimeTypes.put("json", "application/json; charset=utf-8");

		mimeTypes.put("mp3", "audio/mpeg");
		mimeTypes.put("aif", "audio/x-aiff");
		mimeTypes.put("aiff", "audio/x-aiff");
		mimeTypes.put("aifc", "audio/x-aifc");
		mimeTypes.put("swf", "application/x-shockwave-flash");
		mimeTypes.put("avi", "video/x-msvideo");
		mimeTypes.put("m3u", "audio/x-mpegurl");
		mimeTypes.put("m4v", "video/x-m4v");
		mimeTypes.put("m4a", "audio/mp4a-latm");
		mimeTypes.put("m4b", "audio/mp4a-latm");
		mimeTypes.put("m4p", "audio/mp4a-latm");
		mimeTypes.put("m4r", "audio/mp4a-latm");
		mimeTypes.put("mid", "audio/midi");
		mimeTypes.put("midi", "audio/midi");
		mimeTypes.put("mov", "video/quicktime");
		mimeTypes.put("ogg", "application/ogg");
		mimeTypes.put("mp4", "video/mp4");
		mimeTypes.put("png", "image/png");
		mimeTypes.put("jpg", "image/jpeg");
		mimeTypes.put("jpeg", "image/jpeg");
		mimeTypes.put("gif", "image/gif");
		mimeTypes.put("ttf", "application/x-font-ttf");
		mimeTypes.put("css", "text/css");
		mimeTypes.put("svg", "image/svg+xml");
		mimeTypes.put("pdf", "application/pdf");
	}

	/**
	 * Sets the mime type of files with the specified extension to the specified
	 * mime type.
	 *
	 * @param extension the extension to set the mime type for
	 * @param mimeType the mime type for the extension
	 */
	public void setMimeType(String extension, String mimeType) {
		extension = extension.toLowerCase(Locale.ROOT);
		if (mimeType == null) {
			mimeTypes.remove(extension);
		} else {
			mimeTypes.put(extension, mimeType);
		}
	}

	/**
	 * Returns the mime type of the specified file extension.
	 *
	 * @param extension the file extension
	 * @return the mime type
	 */
	public String getMimeType(String extension) {
		return mimeTypes.getOrDefault(extension.toLowerCase(Locale.ROOT), "application/x-octet-stream");
	}

	private final Set<IP> trustedIPs = new HashSet<>();
	private final ReentrantReadWriteLock trustedIPLock = new ReentrantReadWriteLock();
	private final ReentrantReadWriteLock.ReadLock trustedIPRead = trustedIPLock.readLock();
	private final ReentrantReadWriteLock.WriteLock trustedIPWrite = trustedIPLock.writeLock();

	/**
	 * Returns whether the address is in one of the trusted addresses or ranges.
	 *
	 * @param ip an IPv4 or IPv6 address, optionally with an IPv6 scope ID such
	 * as {@code fe80::1%en0}
	 * @return true if a trusted address or range contains it
	 * @throws IllegalArgumentException if the address is invalid
	 */
	public boolean isIPTrusted(String ip) {
		int scopeStart = ip.indexOf('%');
		if (scopeStart != -1) {
			// Link-local IPv6 addresses from InetAddress.getHostAddress() can carry a scope ID
			ip = ip.substring(0, scopeStart);
		}
		IP ipAddr = IP.getIP(ip);
		trustedIPRead.lock();
		try {
			for (IP trusted : trustedIPs) {
				if (trusted.contains(ipAddr)) {
					return true;
				}
			}
			return false;
		} finally {
			trustedIPRead.unlock();
		}
	}

	private void addDefaultTrustedIPs() {
		trustedIPWrite.lock();
		try {
			trustedIPs.add(IP.getIP("127.0.0.0/8"));
			trustedIPs.add(IP.getIP("::1"));
			trustedIPs.add(IP.getIP("10.0.0.0/8"));
			trustedIPs.add(IP.getIP("172.16.0.0/12"));
			trustedIPs.add(IP.getIP("192.168.0.0/16"));
		} finally {
			trustedIPWrite.unlock();
		}
	}

	public List<IP> getTrustedIPs() {
		trustedIPRead.lock();
		try {
			return new ArrayList<>(trustedIPs);
		} finally {
			trustedIPRead.unlock();
		}
	}

	public void trustIP(String ip) {
		trustedIPWrite.lock();
		try {
			trustedIPs.add(IP.getIP(ip));
		} finally {
			trustedIPWrite.unlock();
		}
	}

	public void untrustIP(String ip) {
		trustedIPWrite.lock();
		try {
			trustedIPs.remove(IP.getIP(ip));
		} finally {
			trustedIPWrite.unlock();
		}
	}

	/**
	 * Removes every trusted address and range, including the defaults
	 * (the loopback addresses 127.0.0.0/8 and ::1, and the private ranges
	 * 10.0.0.0/8, 172.16.0.0/12 and 192.168.0.0/16), so only those added
	 * afterwards with {@link #trustIP(String)} are trusted.
	 * <p>
	 * This also stops this server trusting Cloudflare's addresses from
	 * {@code cloudflare-ips.txt}; to trust Cloudflare again, add its ranges
	 * with {@link #trustIP(String)}.
	 */
	public void clearTrustedIPs() {
		trustedIPWrite.lock();
		try {
			trustedIPs.clear();
			cloudflareTrusted = false;
		} finally {
			trustedIPWrite.unlock();
		}
	}

	// Whether Cloudflare's ranges, from the deprecated CloudFlare class,
	// count as trusted proxies. clearTrustedIPs() turns it off.
	private volatile boolean cloudflareTrusted = true;

	// Looks up Cloudflare's ranges. Tests replace it, because CloudFlare only
	// reads its list from the working directory when the class loads.
	@SuppressWarnings("removal")
	volatile Predicate<String> cloudflareRanges = CloudFlare::isCloudFlare;

	/**
	 * Returns whether the address is one of Cloudflare's and this server
	 * still trusts Cloudflare.
	 */
	boolean isCloudflare(String ip) {
		return cloudflareTrusted && cloudflareRanges.test(ip);
	}

	@SuppressWarnings("removal") // the default keeps the old cookie
	private Sessions sessions = Sessions.create(3600000L);

	private final File tmpDir;
	private final Executor executor;

	/**
	 * Get the Sessions object for this HTTPServer.
	 *
	 * @return the sessions object
	 * @deprecated The server will no longer hold the Sessions. Sessions are now used directly: build one with {@link io.siggi.http.session.SessionsBuilder}, which also sets the cookie name, keep it in your application, and call its methods with the request.
	 */
	@Deprecated(since = "1.11", forRemoval = true)
	public Sessions getSessions() {
		return sessions;
	}

	/**
	 * Set the Sessions object for this HTTPServer.
	 *
	 * @param sessions
	 * @deprecated The server will no longer hold the Sessions. Sessions are now used directly: build one with {@link io.siggi.http.session.SessionsBuilder}, which also sets the cookie name, keep it in your application, and call its methods with the request.
	 */
	@Deprecated(since = "1.11", forRemoval = true)
	public void setSessions(Sessions sessions) {
		if (startedProcessing) {
			throw new IllegalStateException("Sessions cannot be changed after starting.");
		}
		this.sessions = sessions;
	}

	private String sessionCookieName = "SessID";

	/**
	 * Returns the name of the session cookie used by
	 * {@link HTTPRequest#getSession()} and by Sessions made with the
	 * deprecated {@code Sessions.create()} methods.
	 *
	 * @return the cookie name
	 * @deprecated The cookie name is now set on the Sessions, with
	 * {@link io.siggi.http.session.SessionsBuilder#setCookieName(String)}.
	 */
	@Deprecated(since = "1.11", forRemoval = true)
	public String getSessionCookieName() {
		return sessionCookieName;
	}

	private final Map<Integer, HTTPResponder> defaultResponders = new HashMap<>();

	private void fillDefaultResponders() {
		defaultResponders.putAll(DefaultResponder.getAll());
	}

	{
		fillDefaultResponders();
	}

	private volatile ErrorPageHandler errorPageHandler = null;

	/**
	 * Sets the handler that customises the error responses the server builds
	 * itself (400, 408, 413, 414, and 500 when a responder throws), for
	 * example to add security headers to them.
	 *
	 * @param errorPageHandler the handler, or null to send the built-in pages
	 * unchanged
	 */
	public void setErrorPageHandler(ErrorPageHandler errorPageHandler) {
		this.errorPageHandler = errorPageHandler;
	}

	/**
	 * Returns the handler set with
	 * {@link #setErrorPageHandler(ErrorPageHandler)}, or null.
	 *
	 * @return the error page handler, or null
	 */
	public ErrorPageHandler getErrorPageHandler() {
		return errorPageHandler;
	}

	public HTTPResponder getDefaultHandler(int code) {
		HTTPResponder r = defaultResponders.get(code);
		if (r == null) {
			r = defaultResponders.get(500);
		}
		return r;
	}

	private int postLimit = 2097152;

	/**
	 * Get the post size limit. This applies to post data excluding file
	 * uploads. Default is 2 MB.
	 *
	 * @return the upload limit in bytes
	 */
	public int getPostLimit() {
		return postLimit;
	}

	/**
	 * Set the post size limit. This applies to post data excluding file
	 * uploads. Default is 2 MB.
	 *
	 * @param postLimit the new post size upload limit
	 */
	public void setPostLimit(int postLimit) {
		this.postLimit = postLimit;
	}

	private long uploadLimit = 2147483648L;

	/**
	 * Get the file size upload limit. Default is 2 GB.
	 *
	 * @return the upload limit in bytes
	 */
	public long getUploadLimit() {
		return uploadLimit;
	}

	/**
	 * Set the file size upload limit. Default is 2 GB. This applies to the
	 * entire multipart/form-data content, including non-file content, if you
	 * need to upload files that are exactly a certain size, give few kb of
	 * extra headroom in addition the size of files you expect to receive.
	 *
	 * @param uploadLimit the new upload limit
	 */
	public void setUploadLimit(long uploadLimit) {
		this.uploadLimit = uploadLimit;
	}

	private int headerSizeLimit = 16384;

	/**
	 * Get the max size of headers. Default is 16 kB.
	 *
	 * @return max size of headers
	 */
	public int getHeaderSizeLimit() {
		return headerSizeLimit;
	}

	/**
	 * Set the max size of headers. Default is 16 kB.
	 *
	 * @param headerSizeLimit the new header size limit
	 */
	public void setHeaderSizeLimit(int headerSizeLimit) {
		this.headerSizeLimit = headerSizeLimit;
	}

	private int requestURISizeLimit = 16384;

	/**
	 * Get the max size of the Request URI line. Default is 16 kB.
	 *
	 * @return the max size of the request URI line
	 */
	public int getRequestURISizeLimit() {
		return requestURISizeLimit;
	}

	/**
	 * Set the max size of the request URI line. Default is 16 kB.
	 *
	 * @param requestURISizeLimit the new request URI size limit
	 */
	public void setRequestURISizeLimit(int requestURISizeLimit) {
		this.requestURISizeLimit = requestURISizeLimit;
	}

	private long requestHeaderTimeout = 30000L;

	/**
	 * Get the time limit for receiving the request line and headers. Default is
	 * 30 seconds.
	 *
	 * @return the time limit in milliseconds, or 0 or less for no limit
	 */
	public long getRequestHeaderTimeout() {
		return requestHeaderTimeout;
	}

	/**
	 * Set the time limit for receiving the request line and headers, counted
	 * from the first byte of the request. A client that sends them slower than
	 * this gets a 408 and is disconnected, so it can't hold a connection open
	 * by trickling in a byte at a time. Default is 30 seconds.
	 *
	 * @param requestHeaderTimeout the time limit in milliseconds, or 0 or less
	 * for no limit
	 */
	public void setRequestHeaderTimeout(long requestHeaderTimeout) {
		this.requestHeaderTimeout = requestHeaderTimeout;
	}

	private boolean ignoringMultipartFormData = false;

	/**
	 * Returns whether HTTPServer will ignore multipart/form-data. See the docs of
	 * {@link HTTPServer#setIgnoringMultipartFormData(boolean)}.
	 *
	 * @return true if HTTPServer is ignoring multipart/form-data.
	 */
	public boolean isIgnoringMultipartFormData() {
		return ignoringMultipartFormData;
	}

	/**
	 * Set whether HTTPServer will ignore multipart/form-data, false by default. If HTTPServer is ignoring
	 * multipart/form-data, the raw stream of data will be available in {@link HTTPRequest#inStream}.
	 *
	 * @param ignore whether to ignore multipart/form-data.
	 */
	public void setIgnoringMultipartFormData(boolean ignore) {
		this.ignoringMultipartFormData = ignore;
	}

	private boolean devMode = false;

	/**
	 * Returns whether HTTPServer is in dev mode. See the docs of {@link HTTPServer#setDevMode(boolean)}.
	 *
	 * @return true if HTTPServer is in dev mode.
	 */
	public boolean isDevMode() {
		return devMode;
	}

	/**
	 * Set whether HTTPServer is in dev mode, false by default. In dev mode, the 500 Internal Server Error page
	 * includes the stack trace of the exception that caused it. Stack traces are always logged to
	 * {@link System#err}. Don't enable this on a public server, as stack traces can reveal details about the server.
	 *
	 * @param devMode whether to enable dev mode.
	 */
	public void setDevMode(boolean devMode) {
		this.devMode = devMode;
	}

	public File getTmpDir() {
		return tmpDir;
	}
}
