package io.github.abdallahalhiary.wardadmissions.platform.persistence;

import io.github.abdallahalhiary.wardadmissions.shared.application.TransactionRunner;
import java.util.function.Supplier;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@link TransactionRunner} on a Spring transaction: READ COMMITTED, joins an enclosing transaction if there is one,
 * rolls back on any exception. Database exceptions that escape are translated into the core's typed errors by
 * {@link PostgresErrors}, so callers never see JDBC or Spring types.
 */
public final class SpringTransactionRunner implements TransactionRunner {

    private final TransactionTemplate template;

    public SpringTransactionRunner(PlatformTransactionManager transactionManager) {
        this.template = new TransactionTemplate(transactionManager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
    }

    @Override
    public <T> T inTransaction(Supplier<T> work) {
        try {
            return template.execute(status -> work.get());
        } catch (DataAccessException | TransactionException e) {
            throw PostgresErrors.translate(e);
        }
    }
}
