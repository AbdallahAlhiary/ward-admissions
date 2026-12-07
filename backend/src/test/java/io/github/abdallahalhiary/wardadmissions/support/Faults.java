package io.github.abdallahalhiary.wardadmissions.support;

import io.github.abdallahalhiary.wardadmissions.audit.domain.AuditEvent;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.function.Predicate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Wraps a repository so that tests can make a named operation fail mid-transaction, and so that any repository call
 * made outside a transaction fails loudly (in PostgreSQL it would silently autocommit, which would hide a service
 * that forgot its transaction).
 *
 * <p>Operation names: {@code read:<entity>}, {@code insert:<entity>}, {@code update:<entity>}, {@code lock:<entity>}
 * and {@code audit:<ACTION>} for audit appends.
 */
public final class Faults {

    private volatile Predicate<String> failWhen = op -> false;

    public void failWhen(Predicate<String> operation) {
        this.failWhen = operation;
    }

    public void clear() {
        failWhen = op -> false;
    }

    public <T> T wrap(Class<T> port, T target, String entity) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(target, args);
            }
            String operation = operation(method.getName(), entity, args);
            if (!TransactionSynchronizationManager.isActualTransactionActive()) {
                throw new IllegalStateException(operation + " called outside a transaction");
            }
            if (failWhen.test(operation)) {
                throw new InjectedFailure(operation);
            }
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        };
        return port.cast(Proxy.newProxyInstance(port.getClassLoader(), new Class<?>[] {port}, handler));
    }

    private static String operation(String method, String entity, Object[] args) {
        if (method.equals("append") && args != null && args.length == 1 && args[0] instanceof AuditEvent event) {
            return "audit:" + event.action();
        }
        for (String verb : new String[] {"insert", "update", "lock", "claim", "complete"}) {
            if (method.startsWith(verb)) {
                return verb + ":" + entity;
            }
        }
        if (method.startsWith("next")) {
            return "sequence:" + entity;
        }
        return "read:" + entity;
    }
}
