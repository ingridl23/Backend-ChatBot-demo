package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.chat.demo.model.QueryLog;
import com.chat.demo.model.QueryOutcome;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.repository.QueryLogRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.service.rag.QueryLogService;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class QueryLogServiceImpl implements QueryLogService{

	private static final Logger log = LoggerFactory.getLogger(QueryLogServiceImpl.class);

	private final QueryLogRepository  queryRepo;
	private final OrganizationRepository organizationRepository;
	private final AreaRepository areaRepository;
	private final UserRepository userRepository;
	
	@Override
	public QueryLog save(QueryLog queryLog) {
		 return queryRepo.save(queryLog);
	}

	@Override
	public Optional<QueryLog> findById(Long id) {
	    return queryRepo.findById(id);
	}

	@Override
	public List<QueryLog> findByUser(Long userId) {
		 return queryRepo.findByUserId(userId);
	}

	@Override
	public List<QueryLog> findByOrganization(Long organizationId) {
		return queryRepo.findByOrganizationId(organizationId);
	}

	@Override
	public List<QueryLog> findFailedQueries() {
		return queryRepo.findBySuccess(false);
	}

	@Override
	public void delete(Long id) {
		queryRepo.deleteById(id);
		
	}

	@Override
	public void record(Entry entry) {
		try {
			queryRepo.save(QueryLog.builder()
					.organization(entry.organizationId() != null
							? organizationRepository.getReferenceById(entry.organizationId()) : null)
					.area(entry.areaId() != null ? areaRepository.getReferenceById(entry.areaId()) : null)
					.user(entry.userId() != null ? userRepository.getReferenceById(entry.userId()) : null)
					.conversationId(entry.conversationId())
					.question(entry.question())
					.outcome(entry.outcome())
					.success(entry.outcome() == QueryOutcome.ANSWERED)
					.provider(entry.provider())
					.model(entry.model())
					.promptTokens(entry.promptTokens())
					.completionTokens(entry.completionTokens())
					.chunksFound(entry.chunksFound())
					.responseTimeMs(entry.responseTimeMs())
					.createdAt(LocalDateTime.now())
					.build());
		} catch (RuntimeException e) {
			// Las estadísticas no pueden romper el chat.
			log.warn("Could not record chat query (conversation {}, outcome {}): {}",
					entry.conversationId(), entry.outcome(), e.getMessage());
		}
	}

}
