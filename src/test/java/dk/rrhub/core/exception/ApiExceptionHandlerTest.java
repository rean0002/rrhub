package dk.rrhub.core.exception;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ApiExceptionHandlerTest {

    @Test
    void sqlStateFindesIDenInderste() {
        SQLException deadlock = new SQLException("deadlock detected", "40P01");
        CannotAcquireLockException e = new CannotAcquireLockException("lås",
                new RuntimeException("Hibernate", deadlock));
        assertEquals("40P01", ApiExceptionHandler.sqlState(e));
    }

    @Test
    void udenSqlExceptionErSqlStateUkendt() {
        assertEquals("ukendt", ApiExceptionHandler.sqlState(new CannotAcquireLockException("lås")));
    }
}
