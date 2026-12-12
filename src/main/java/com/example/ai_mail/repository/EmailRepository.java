package com.example.ai_mail.repository;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.EmailListItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface EmailRepository extends JpaRepository<Email, Long> {
    Optional<Email> findFirstByZohoMessageId(String id);

    @Transactional
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Email> findByZohoMessageId(String id);

    @Query(value = """
            select e.id as id, e.subject as subject, e.senderEmail as senderEmail,
                   e.summary as summary, e.tone as tone, e.receivedAt as receivedAt
            from Email e
            order by case when e.receivedAt is null then 1 else 0 end,
                     e.receivedAt desc, e.id desc
            """,
            countQuery = "select count(e) from Email e")
    Page<EmailListItem> findAllForList(Pageable pageable);
}
