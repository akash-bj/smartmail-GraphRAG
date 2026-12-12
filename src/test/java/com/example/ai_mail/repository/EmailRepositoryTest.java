package com.example.ai_mail.repository;

import com.example.ai_mail.model.Email;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ActiveProfiles("test")
class EmailRepositoryTest {
    @Autowired
    private EmailRepository repository;

    @Test
    void findsByZohoIdAndOrdersReceivedTimeDescendingWithNullsLast() {
        Email older = repository.save(new Email("older", "a@example.test", "Older", "body",
                LocalDateTime.of(2025, 1, 1, 10, 0)));
        Email newer = repository.save(new Email("newer", "b@example.test", "Newer", "body",
                LocalDateTime.of(2025, 1, 2, 10, 0)));
        Email undated = repository.save(new Email("undated", "c@example.test", "Undated", "body", null));
        repository.flush();

        assertThat(repository.findByZohoMessageId("newer")).contains(newer);
        assertThat(repository.findAllForList(PageRequest.of(0, 50)).getContent())
                .extracting(item -> item.getId())
                .containsExactly(newer.getId(), older.getId(), undated.getId());
    }
}
