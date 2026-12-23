package com.queryvault.adt.adt;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.OperationCanceledException;

import com.queryvault.adt.adt.AdtBridge.ArgumentMismatch;
import com.queryvault.adt.adt.AdtBridge.RawXml;
import com.queryvault.adt.code.CodeFetcher.Missing;

/**
 * Reads source code over a project's existing ADT connection: a plain GET on the same addresses the ADT editors use,
 * e.g. /sap/bc/adt/oo/classes/zcl_x/source/main. It never writes, locks or activates anything.
 * Kept apart from the SQL request in {@link AdtBridge}, so changes here can't affect queries.
 */
public final class AdtSource {

    private static final String REST_FACTORY = "com.sap.adt.communication.resources.AdtRestResourceFactory";
    private static final String CONTENT_HANDLER = "com.sap.adt.communication.content.IContentHandler";
    private static final String RESPONSE = "com.sap.adt.communication.message.IResponse";
    private static final String TEXT = "text/plain";

    private AdtSource() {}

    /** Returns the text at an ADT path. Throws {@link Missing} if the server says there is nothing there. */
    public static String read(AdtSystem s, String path, IProgressMonitor monitor) throws Exception {
        try {
            return new String(get(s, path, monitor), StandardCharsets.UTF_8);
        } catch (OperationCanceledException e) {
            throw e;
        } catch (Exception e) {
            if (isAnswer(e, "NotFound")) throw new Missing(AdtBridge.describe(e), e);
            int query = path.indexOf("?version=active");
            if (query > 0 && isAnswer(e, "BadRequest")) {
                // an address that doesn't know the version parameter: its default is the active version
                return read(s, path.substring(0, query), monitor);
            }
            throw new Exception(AdtBridge.describe(e) + (isAnswer(e, "") ? "" : " [GET " + path + "]"), e);
        }
    }

    /** ADT reports the server's answers as Resource...Exception, e.g. ResourceNotFoundException. */
    private static boolean isAnswer(Throwable t, String kind) {
        for (int depth = 0; t != null && depth < 10; depth++, t = t.getCause()) {
            String n = t.getClass().getSimpleName();
            if (n.startsWith("Resource") && n.endsWith("Exception") && n.contains(kind)) return true;
        }
        return false;
    }

    private static byte[] get(AdtSystem s, String path, IProgressMonitor monitor) throws Exception {
        URI uri = new URI(path);
        Object factory = AdtBridge.cls(REST_FACTORY).getMethod("createRestResourceFactory").invoke(null);
        Object resource = AdtBridge.invoke(
                AdtBridge.compatible(factory, "createResourceWithStatelessSession", uri, s.destinationId),
                factory, uri, s.destinationId);
        Object handler = AdtBridge.handler(AdtBridge.cls(CONTENT_HANDLER), TEXT, RawXml.class);
        AdtBridge.invoke(AdtBridge.compatible(resource, "addContentHandler", handler), resource, handler);

        try {
            return ((RawXml) call(resource, monitor, RawXml.class)).bytes;
        } catch (OperationCanceledException e) {
            throw e;
        } catch (Exception e) {
            if (isAnswer(e, "")) throw e; // the server answered: asking again won't help
            // ADT didn't use our reader: take the response object and read its body ourselves
            try {
                Object response = call(resource, monitor, AdtBridge.cls(RESPONSE));
                Object body = AdtBridge.call(response, "getBody");
                return AdtBridge.readAll((InputStream) AdtBridge.call(body, "getContent"));
            } catch (Exception second) {
                if (isAnswer(second, "")) throw second;
                e.addSuppressed(second);
                throw e;
            }
        }
    }

    /** Calls the get(...) variant that fits: get(IProgressMonitor, [IHeaders,] Class, IQueryParameter[]). */
    private static Object call(Object resource, IProgressMonitor monitor, Class<?> resultType) throws Exception {
        List<Method> candidates = new ArrayList<>();
        for (Method m : AdtBridge.publicMethods(resource.getClass())) {
            if (m.getName().equals("get") && !candidates.contains(m)) candidates.add(m);
        }
        // variants with headers first (the server wants an Accept header), then the ones with fewer parameters
        candidates.sort((a, b) -> headerIndex(a) != headerIndex(b) ? headerIndex(b) - headerIndex(a)
                : a.getParameterCount() - b.getParameterCount());
        List<String> tried = new ArrayList<>();
        for (Method m : candidates) {
            Object[] args = arguments(m, monitor, resultType, tried);
            if (args == null) continue;
            try {
                return AdtBridge.invoke(m, resource, args);
            } catch (ArgumentMismatch e) {
                tried.add(AdtBridge.signature(m) + " -> " + e.getMessage());
            }
        }
        throw new NoSuchMethodException("No usable get(...) on " + resource.getClass().getName() + ". Available: "
                + AdtBridge.signatures(resource.getClass(), "get")
                + (tried.isEmpty() ? "" : ". Tried: " + String.join("; ", tried)));
    }

    /** 1 if the second parameter is the headers object (it comes before the result class), else 0. */
    private static int headerIndex(Method m) {
        Class<?>[] p = m.getParameterTypes();
        return p.length >= 3 && p[2] == Class.class && !p[1].isPrimitive() ? 1 : 0;
    }

    /** Fills the parameters by type; null if this variant has a parameter we don't know. */
    private static Object[] arguments(Method m, IProgressMonitor monitor, Class<?> resultType, List<String> tried) {
        Class<?>[] p = m.getParameterTypes();
        if (p.length < 2 || !p[0].isInstance(monitor)) return null;
        Object[] args = new Object[p.length];
        args[0] = monitor;
        int i = 1;
        if (headerIndex(m) == 1) {
            try {
                args[i++] = acceptText(p[1]);
            } catch (Exception e) {
                tried.add(AdtBridge.signature(m) + " -> no Accept header: " + AdtBridge.describe(e));
                return null;
            }
        }
        if (p[i] != Class.class) return null;
        args[i++] = resultType;
        if (i == p.length) return args;
        if (i != p.length - 1 || !p[i].isArray()) return null;
        args[i] = java.lang.reflect.Array.newInstance(p[i].getComponentType(), 0);
        return args;
    }

    /** An IHeaders object with "Accept: text/plain", built with ADT's HeadersFactory. */
    private static Object acceptText(Class<?> headersType) throws Exception {
        StringBuilder seen = new StringBuilder();
        for (String name : new String[] { headersType.getPackage().getName() + ".HeadersFactory",
                "com.sap.adt.communication.message.HeadersFactory", "com.sap.adt.communication.resources.HeadersFactory" }) {
            Class<?> factory;
            try {
                factory = AdtBridge.cls(name);
            } catch (ClassNotFoundException e) {
                continue;
            }
            seen.append(' ').append(name);
            for (Method m : factory.getMethods()) {
                if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0
                        && headersType.isAssignableFrom(m.getReturnType())) {
                    Object headers = m.invoke(null);
                    if (headers != null && addAccept(factory, headers)) return headers;
                }
            }
        }
        throw new NoSuchMethodException("Can't build headers of type " + headersType.getName() + ". Factories:" + seen);
    }

    /** Adds the field directly (add/set(String, String)) or through a field object made by the factory. */
    private static boolean addAccept(Class<?> factory, Object headers) throws Exception {
        for (Method m : AdtBridge.publicMethods(headers.getClass())) {
            if (isAdder(m) && m.getParameterCount() == 2 && takesNameAndValue(m)) {
                AdtBridge.invoke(m, headers, nameAndValue(m));
                return true;
            }
        }
        for (Method f : factory.getMethods()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getParameterCount() != 2 || !takesNameAndValue(f)) continue;
            Object field = f.invoke(null, nameAndValue(f));
            if (field == null) continue;
            for (Method m : AdtBridge.publicMethods(headers.getClass())) {
                if (isAdder(m) && m.getParameterCount() == 1 && m.getParameterTypes()[0].isInstance(field)) {
                    AdtBridge.invoke(m, headers, field);
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAdder(Method m) {
        String n = m.getName();
        return n.startsWith("add") || n.startsWith("set") || n.startsWith("put");
    }

    private static boolean takesNameAndValue(Method m) {
        Class<?>[] p = m.getParameterTypes();
        return p[0] == String.class && (p[1] == String.class || p[1] == String[].class);
    }

    private static Object[] nameAndValue(Method m) {
        return new Object[] { "Accept", m.getParameterTypes()[1] == String.class ? TEXT : new String[] { TEXT } };
    }
}
