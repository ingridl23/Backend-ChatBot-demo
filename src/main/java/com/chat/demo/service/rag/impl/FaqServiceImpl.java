package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import com.chat.demo.dto.FaqRequest;
import com.chat.demo.dto.FaqResponse;
import com.chat.demo.mapper.FaqMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.Faq;
import com.chat.demo.model.Organization;
import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.FaqRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.service.rag.FaqService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class FaqServiceImpl implements FaqService{

	 private final FaqRepository faqRepo;
	 private final FaqMapper mapper;
	 private final OrganizationRepository organizationRepository;
	 private final AreaRepository areaRepository;



		@Override
		public FaqResponse save(FaqRequest faq) {
			Faq entity = mapper.toEntity(faq);

			// El mapper no asigna organización ni área: se resuelven acá. El controller ya
			// fijó organizationId con el del usuario autenticado; el área tiene que ser de
			// esa misma organización.
			Organization organization = organizationRepository.findById(faq.getOrganizationId())
					.orElseThrow(() -> new RuntimeException("Organization not found"));
			entity.setOrganization(organization);
			entity.setArea(resolveArea(faq.getAreaId(), organization.getId()));
			entity.setPriority(faq.getPriority());
			entity.setIsActive(faq.getIsActive());

			  entity.setCreatedAt(LocalDateTime.now());
		        entity.setUploadedAt(LocalDateTime.now());

		        Faq saved = faqRepo.save(entity);

		        return mapper.toResponse(saved);
		}

		@Override
		public FaqResponse update(Long id, FaqRequest faq) {
			   Faq existing = faqRepo.findById(id)
		                .orElseThrow(() -> new RuntimeException("FAQ not found"));

		        existing.setQuestion(faq.getQuestion());
		        existing.setAnswer(faq.getAnswer());
		        existing.setPriority(faq.getPriority());
		        existing.setIsActive(faq.getIsActive());
		    	existing.setUploadedAt(LocalDateTime.now());
		        Faq saved =
		                faqRepo.save(existing);

		        return mapper.toResponse(saved);
		}

	private Area resolveArea(Long areaId, Long organizationId) {
		if (areaId == null) {
			return null;
		}
		Area area = areaRepository.findById(areaId)
				.orElseThrow(() -> new RuntimeException("Area not found"));
		if (area.getOrganization() == null || !area.getOrganization().getId().equals(organizationId)) {
			throw new AccessDeniedException("Area does not belong to the authenticated user's organization");
		}
		return area;
	}

	@Override
	public Optional<FaqResponse> findById(Long id) {

	    return faqRepo.findById(id).map(mapper::toResponse);
	}

	@Override
	public Optional<FaqResponse> findByQuestion(String question, Long organizationId) {
		return faqRepo.findFirstByQuestionAndOrganizationId(question, organizationId).map(mapper::toResponse);
	}

	@Override
	public List <FaqResponse>findByOrganization(Long organizationId) {
		return faqRepo.findByOrganizationId(organizationId)
				  .stream()
		            .map(mapper::toResponse)
		            .toList();
	}

	@Override
	public List <FaqResponse> findByArea(Long areaId) {
		return faqRepo.findByAreaId(areaId)
				.stream()
	            .map(mapper::toResponse)
	            .toList();
	}

	@Override
	public List<FaqResponse> findActiveByOrganization(Long organizationId) {
		return faqRepo.findByOrganizationIdAndIsActiveTrue(organizationId)
				.stream()
	            .map(mapper::toResponse)
	            .toList();
	}

	@Override
	public boolean belongsToOrganization(Long id, Long organizationId) {
		return faqRepo.existsByIdAndOrganizationId(id, organizationId);
	}

	@Override
	public void delete(Long id) {
		faqRepo.deleteById(id);

	}



}
