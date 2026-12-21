package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.chat.demo.dto.FaqRequest;
import com.chat.demo.dto.FaqResponse;
import com.chat.demo.mapper.FaqMapper;

import com.chat.demo.model.Area;
import com.chat.demo.model.Faq;

import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.FaqRepository;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.FaqService;

import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

/**
 * Todas las operaciones quedan acotadas a la organización del usuario autenticado;
 * el organizationId del body se ignora.
 */
@Service
@RequiredArgsConstructor
public class FaqServiceImpl implements FaqService{

	 private final FaqRepository faqRepo;
	 private final FaqMapper mapper;
	 private final AreaRepository areaRepo;
	 private final CurrentUserProvider currentUserProvider;

	 private Faq loadOwned(Long id) {
		 return faqRepo.findByIdAndOrganizationId(id, currentUserProvider.organizationId())
				 .orElseThrow(() -> new ResourceNotFoundException("FAQ not found"));
	 }

	 // El área es opcional, pero si viene debe ser de la organización del caller.
	 private Area resolveArea(Long areaId) {
		 if (areaId == null) {
			 return null;
		 }
		 Area area = areaRepo.findById(areaId)
				 .orElseThrow(() -> new ResourceNotFoundException("Area not found"));
		 currentUserProvider.assertSameOrganization(
				 area.getOrganization() != null ? area.getOrganization().getId() : null);
		 return area;
	 }

		@Override
		public FaqResponse save(FaqRequest faq) {
			Faq entity = mapper.toEntity(faq);

			entity.setOrganization(currentUserProvider.requireUser().getOrganization());
			entity.setArea(resolveArea(faq.getAreaId()));
			entity.setPriority(faq.getPriority());
			entity.setIsActive(faq.getIsActive());
			entity.setCreatedAt(LocalDateTime.now());
			entity.setUploadedAt(LocalDateTime.now());

			Faq saved = faqRepo.save(entity);

			return mapper.toResponse(saved);
		}

		@Override
		public FaqResponse update(Long id, FaqRequest faq) {
			Faq existing = loadOwned(id);

			existing.setQuestion(faq.getQuestion());
			existing.setAnswer(faq.getAnswer());
			existing.setPriority(faq.getPriority());
			existing.setIsActive(faq.getIsActive());
			if (faq.getAreaId() != null) {
				existing.setArea(resolveArea(faq.getAreaId()));
			}
			existing.setUploadedAt(LocalDateTime.now());
			Faq saved = faqRepo.save(existing);

			return mapper.toResponse(saved);
		}



	@Override
	public Optional<FaqResponse> findById(Long id) {
	    return faqRepo.findByIdAndOrganizationId(id, currentUserProvider.organizationId())
	    		.map(mapper::toResponse);
	}

	@Override
	public Optional<FaqResponse> findByQuestion(String question) {
		return faqRepo.findFirstByQuestionAndOrganizationId(question, currentUserProvider.organizationId())
				.map(mapper::toResponse);
	}

	@Override
	public List <FaqResponse>findByOrganization(Long organizationId) {
		currentUserProvider.assertSameOrganization(organizationId);
		return faqRepo.findByOrganizationId(organizationId)
				  .stream()
		            .map(mapper::toResponse)
		            .toList();
	}

	@Override
	public List <FaqResponse> findByArea(Long areaId) {
		resolveArea(areaId);
		return faqRepo.findByAreaId(areaId)
				.stream()
	            .map(mapper::toResponse)
	            .toList();
	}

	@Override
	public List<FaqResponse> findActive() {
		return faqRepo.findByOrganizationIdAndIsActiveTrue(currentUserProvider.organizationId())
				.stream()
	            .map(mapper::toResponse)
	            .toList();
	}

	@Override
	public void delete(Long id) {
		faqRepo.delete(loadOwned(id));
	}



}
