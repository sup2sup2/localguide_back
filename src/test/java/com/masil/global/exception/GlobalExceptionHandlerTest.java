package com.masil.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLTransientConnectionException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.catalina.connector.ClientAbortException;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.converter.HttpMessageNotWritableException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

import com.masil.user.dao.UserDao;
import com.masil.user.domain.User;

@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {
    private final UserDao users = mock(UserDao.class);
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(users);

    @AfterEach
    void clearLogin() {
        SecurityContextHolder.clearContext();
    }

    /** 요청한 회원이 사라졌을 때만 401입니다. 다른 회원이면 404이고, 회원과 관계없는 외래키는 서버 오류입니다. */
    @Test
    void missingMembersAreToldApartByWhoIsGone(CapturedOutput output) {
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(
                Jwt.withTokenValue("t").header("alg", "none").subject("7").build()));
        assertThat(handler.dataIntegrity(foreignKey("likes", "user_id", "users")).getStatusCode().value())
                .isEqualTo(401);
        when(users.findById(7L)).thenReturn(Optional.of(mock(User.class)));
        assertThat(handler.dataIntegrity(foreignKey("chat_participants", "user_id", "users")).getStatusCode().value())
                .isEqualTo(404);
        assertThat(output).doesNotContain("Unhandled exception");

        when(users.findById(7L)).thenReturn(Optional.empty());
        assertThat(handler.dataIntegrity(foreignKey("likes", "post_id", "local_posts")).getStatusCode().value())
                .isEqualTo(500);
        assertThat(handler.dataIntegrity(new DuplicateKeyException("uk", new SQLException("Duplicate", "23000", 1062)))
                .getStatusCode().value()).isEqualTo(500);
        assertThat(output).contains("Unhandled exception");
    }

    private static DataIntegrityViolationException foreignKey(String table, String column, String parent) {
        return new DataIntegrityViolationException("insert", new SQLIntegrityConstraintViolationException(
                "Cannot add or update a child row: a foreign key constraint fails (`masil`.`%s`, CONSTRAINT `fk` FOREIGN KEY (`%s`) REFERENCES `%s` (`%s`) ON DELETE CASCADE)"
                        .formatted(table, column, parent, column), "23000", 1452));
    }

    @Test
    void clientThatLeftIsNotAServerError(CapturedOutput output) {
        var aborted = new ClientAbortException(new IOException("Broken pipe"));
        assertThat(handler.unexpected(aborted)).isNull();
        assertThat(handler.unexpected(new HttpMessageNotWritableException("json", aborted))).isNull();
        assertThat(handler.unexpected(new AsyncRequestNotUsableException("gone"))).isNull();
        assertThat(output).doesNotContain("Unhandled exception");
    }

    /** DB나 외부 API와의 연결이 끊긴 것은 서버 오류입니다. */
    @Test
    void brokenConnectionsBehindTheServerAreStillErrors(CapturedOutput output) {
        List<Exception> failures = new ArrayList<>();
        for (IOException cause : List.of(new IOException("Connection reset by peer"), new IOException("Broken pipe"),
                new EOFException("Can not read response from server"), new ConnectException("Connection refused"))) {
            var sql = new SQLTransientConnectionException("pool", cause);
            failures.addAll(List.of(cause, new UncheckedIOException(cause), new ResourceAccessException("api", cause),
                    new DataAccessResourceFailureException("db", cause),
                    new CannotCreateTransactionException("begin", sql), new TransactionSystemException("commit", sql)));
        }
        failures.add(new UncheckedIOException(new IOException("No space left on device")));

        for (int i = 0; i < failures.size(); i++) {
            assertThat(handler.unexpected(failures.get(i))).as(failures.get(i).toString()).isNotNull()
                    .satisfies(response -> assertThat(response.getStatusCode().value()).isEqualTo(500));
            assertThat(output.toString().split("Unhandled exception", -1)).hasSize(i + 2);
        }
    }

    @Test
    void unreadableParametersAreBadRequestsAndTooLargeOnesAre413() {
        assertThat(handler.invalidParameter(new InvalidParameterException("bad")).getStatusCode().value())
                .isEqualTo(400);
        assertThat(handler.invalidParameter(new InvalidParameterException("large", 413)).getStatusCode().value())
                .isEqualTo(413);
    }
}
