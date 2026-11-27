package lab;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;
import org.apache.catalina.Context;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;

/**
 * A small MCP server (Java SDK, Streamable HTTP) with bearer-token authentication in a servlet filter.
 * Its tools keep private notes per MCP session.
 *
 * SESSION_BINDING=off: authentication only, the way many integrations stop.
 * SESSION_BINDING=on : also binds each session to the user who created it, as the SDK docs recommend
 *                      ("Authentication and Session Binding").
 *
 * Two fictitious users: Papa-Figo and Chico do Pentest, each with a valid token.
 */
public class NotesServer {

	static final Map<String, String> TOKENS = Map.of("token-papafigo", "papafigo", "token-chico", "chico");

	static final Map<String, List<String>> NOTES = new ConcurrentHashMap<>();

	/** Authentication: 401 without a valid token; the user goes into a request attribute. */
	public static class BearerFilter implements Filter {

		@Override
		public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
				throws IOException, ServletException {
			HttpServletRequest r = (HttpServletRequest) req;
			String h = r.getHeader("Authorization");
			String user = h != null && h.startsWith("Bearer ") ? TOKENS.get(h.substring(7)) : null;
			if (user == null) {
				((HttpServletResponse) res).sendError(401, "invalid token");
				return;
			}
			r.setAttribute("user", user);
			chain.doFilter(req, res);
		}

	}

	/**
	 * Session binding, placed after authentication. It records the user when the transport sets the
	 * Mcp-Session-Id header on the initialize response, and answers 404 (the status of an unknown session)
	 * when a later request presents that session id with another user.
	 */
	public static class SessionBindingFilter implements Filter {

		static final String HEADER = "Mcp-Session-Id";

		final Map<String, String> owners = new ConcurrentHashMap<>();

		@Override
		public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain)
				throws IOException, ServletException {
			HttpServletRequest r = (HttpServletRequest) req;
			String user = (String) r.getAttribute("user");
			String sid = r.getHeader(HEADER);
			if (sid != null) {
				String owner = owners.get(sid);
				if (owner != null && !owner.equals(user)) {
					((HttpServletResponse) res).sendError(404);
					return;
				}
				chain.doFilter(req, res);
				return;
			}
			chain.doFilter(req, new HttpServletResponseWrapper((HttpServletResponse) res) {
				@Override
				public void setHeader(String name, String value) {
					if (HEADER.equalsIgnoreCase(name)) {
						owners.put(value, user);
					}
					super.setHeader(name, value);
				}

				@Override
				public void addHeader(String name, String value) {
					if (HEADER.equalsIgnoreCase(name)) {
						owners.put(value, user);
					}
					super.addHeader(name, value);
				}
			});
		}

	}

	static CallToolResult text(String s) {
		return CallToolResult.builder().content(List.of(TextContent.builder(s).build())).isError(false).build();
	}

	static void addFilter(Context ctx, String name, Filter filter) {
		FilterDef fd = new FilterDef();
		fd.setFilterName(name);
		fd.setFilter(filter);
		fd.setAsyncSupported("true");
		ctx.addFilterDef(fd);
		FilterMap fm = new FilterMap();
		fm.setFilterName(name);
		fm.addURLPattern("/*");
		ctx.addFilterMap(fm);
	}

	public static void main(String[] args) throws Exception {
		int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
		boolean binding = "on".equals(System.getenv("SESSION_BINDING"));

		var transport = HttpServletStreamableServerTransportProvider.builder()
			.mcpEndpoint("/mcp")
			.contextExtractor(req -> McpTransportContext.create(Map.of("user", req.getAttribute("user"))))
			.build();
		Map<String, Object> schema = Map.of("type", "object", "properties", Map.of("text", Map.of("type", "string")));
		var addNote = McpServerFeatures.SyncToolSpecification.builder()
			.tool(Tool.builder("add_note", schema).description("Store a private note in this session").build())
			.callHandler((ex, req) -> {
				NOTES.computeIfAbsent(ex.sessionId(), k -> new CopyOnWriteArrayList<>())
					.add(String.valueOf(req.arguments().get("text")));
				return text("saved");
			})
			.build();
		var readNotes = McpServerFeatures.SyncToolSpecification.builder()
			.tool(Tool.builder("read_notes", schema).description("Read the private notes of this session").build())
			.callHandler((ex, req) -> text("notes=" + NOTES.getOrDefault(ex.sessionId(), List.of())))
			.build();
		var server = McpServer.sync(transport)
			.serverInfo("notes", "1.0.0")
			.capabilities(ServerCapabilities.builder().tools(false).build())
			.tools(List.of(addNote, readNotes))
			.build();

		Tomcat tomcat = new Tomcat();
		tomcat.setPort(port);
		String base = System.getProperty("java.io.tmpdir");
		tomcat.setBaseDir(base);
		Context ctx = tomcat.addContext("", base);
		var w = ctx.createWrapper();
		w.setName("mcp");
		w.setServlet(transport);
		w.setAsyncSupported(true);
		ctx.addChild(w);
		ctx.addServletMappingDecoded("/*", "mcp");
		addFilter(ctx, "auth", new BearerFilter());
		if (binding) {
			addFilter(ctx, "session-binding", new SessionBindingFilter());
		}
		tomcat.getConnector();
		tomcat.start();
		System.out.println("READY port=" + port + " session_binding=" + (binding ? "on" : "off"));
		tomcat.getServer().await();
		server.close();
	}

}
