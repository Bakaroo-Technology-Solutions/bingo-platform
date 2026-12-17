package com.bakaroo.bingo.backend.feature.game.repository;

import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DrawEventRepository extends JpaRepository<DrawEvent, Long> {

    List<DrawEvent> findBySessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(Long sessionId, int sequenceNo);

    List<DrawEvent> findBySessionIdOrderBySequenceNoAsc(Long sessionId);

    Optional<DrawEvent> findTopBySessionIdOrderBySequenceNoDesc(Long sessionId);

    long countBySessionId(Long sessionId);

    @Query("select d.session.id, count(d) from DrawEvent d where d.session.id in :sessionIds group by d.session.id")
    List<Object[]> countBySessionIds(@Param("sessionIds") Collection<Long> sessionIds);
}
