package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.chat.demo.dto.DocumentRequest;
import com.chat.demo.dto.DocumentResponse;
import com.chat.demo.mapper.DocumentMapper;

import com.chat.demo.model.Area;

import com.chat.demo.model.DocumentStored;
import com.chat.demo.model.Organization;
import com.chat.demo.model.User;
import com.chat.demo.model.DocumentStatus;

import org.springframework.jdbc.core.JdbcTemplate;

import com.chat.demo.repository.AreaRepository;
import com.chat.demo.repository.DocumentChunkRepository;
import com.chat.demo.repository.DocumentRepository;
import com.chat.demo.repository.DocumentStatusRepository;
import com.chat.demo.repository.OrganizationRepository;
import com.chat.demo.repository.UserRepository;
import com.chat.demo.service.rag.DocumentService;
import com.chat.demo.service.rag.RagService;

import lombok.RequiredArgsConstructor;

import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Service
@RequiredArgsConstructor
public class DocumentServiceImpl implements DocumentService {

	private static final Logger log = LoggerFactory.getLogger(DocumentServiceImpl.class);

	private final DocumentRepository documentRepository;
	private final DocumentChunkRepository chunkRepository;
	private final DocumentStatusRepository docStatusRepo;
	private final AreaRepository areaRepo;
	private final DocumentMapper mapper;
	private final OrganizationRepository organizationRepo;
	private final RagService ragService;
	private final UserRepository userRepo;
	private final JdbcTemplate jdbcTemplate;

	@Override
	public DocumentResponse save(DocumentRequest document) {
		
		DocumentStored entity = mapper.toEntity(document);
	    
		DocumentStatus status = docStatusRepo.findById(document.getStatusId())
	            .orElseThrow(() -> new RuntimeException("Status not found"));

	    Set<Area> areas = resolveAreas(document.getAreaIds(), document.getOrganizationId());

	    Organization organization = organizationRepo
	            .findById(document.getOrganizationId())
	            .orElseThrow(() -> new RuntimeException("Organization not found"));

	    User user = userRepo.findById(document.getUploadedById())
	            .orElseThrow(() -> new RuntimeException("User not found"));


	    entity.setStatus(status);
	    entity.setAreas(areas);
	    entity.setOrganization(organization);
	    entity.setUploadedBy(user);
		entity.setCreatedAt(LocalDateTime.now());
	    entity.setUploadedAt(LocalDateTime.now());

	        DocumentStored saved =
	                documentRepository.save(entity);

	        return mapper.toResponse(saved);
	}

	@Override
	public DocumentResponse update(Long id, DocumentRequest document) {

	    DocumentStored existing = documentRepository.findById(id)
	            .orElseThrow(() ->
	                    new RuntimeException("Document not found"));

	    existing.setTitle(document.getTitle());
	    existing.setFileSize(document.getFileSize());
	    existing.setFileName(document.getFileName());
	    existing.setMimeType(document.getMimeType());

	    // STATUS

	    if (document.getStatusId() != null) {

	        DocumentStatus docStatus =
	                docStatusRepo.findById(document.getStatusId())
	                .orElseThrow(() ->
	                        new RuntimeException("Document status not found"));

	        existing.setStatus(docStatus);
	    }

	    // AREAS

	    if (document.getAreaIds() != null) {
	        existing.setAreas(resolveAreas(document.getAreaIds(), existing.getOrganization().getId()));
	    }

	    DocumentStored saved =
	            documentRepository.save(existing);

	    return mapper.toResponse(saved);
	}

	// Las áreas asignadas a un documento tienen que ser de la misma organización que el
	// documento (el SUPER_ADMIN carga documentos para cualquier organización, así que no
	// alcanza con validar contra la organización del que llama).
	private Set<Area> resolveAreas(List<Long> areaIds, Long organizationId) {
	    if (areaIds == null || areaIds.isEmpty()) {
	        return new HashSet<>();
	    }
	    Set<Area> areas = new HashSet<>(areaRepo.findAllById(areaIds));
	    if (areas.size() != new HashSet<>(areaIds).size()) {
	        throw new RuntimeException("One or more areaIds not found");
	    }
	    boolean allInOrganization = areas.stream().allMatch(a -> a.getOrganization() != null
	            && a.getOrganization().getId().equals(organizationId));
	    if (!allInOrganization) {
	        throw new AccessDeniedException("One or more areas do not belong to the document's organization");
	    }
	    return areas;
	}

	@Override
	public List<DocumentResponse> findById(Long id) {

		   return documentRepository.findById(id).stream()
		            .map(mapper::toResponse).toList();
	}

	@Override
	public List<DocumentResponse> findByTitle(String title) {
		
		  return documentRepository.findByTitle(title)
				  .stream().map(mapper::toResponse).toList();
		
		
	}

	@Override
	public List<DocumentResponse> findByOrganization(Long organizationId) {
		  return documentRepository.findByOrganizationId(organizationId)
		            .stream()
		            .map(mapper::toResponse)
		            .toList();
	}

	@Override
	public List<DocumentResponse> findByOrganizationScoped(Long organizationId, Long callerAreaId) {
		List<DocumentStored> docs = callerAreaId == null
				? documentRepository.findByOrganizationId(organizationId)
				: documentRepository.findByOrganizationAndAreaOrGlobal(organizationId, callerAreaId);
		return docs.stream().map(mapper::toResponse).toList();
	}

	@Override
	public List<DocumentResponse> findByArea(Long areaId) {
		
		
		 return  documentRepository.findByAreasId(areaId).stream().map(mapper::toResponse).toList();
	}

	@Override
	public List<DocumentResponse> findByUploadedBy(Long userId) {
	
		 return documentRepository.findByUploadedById(userId)
				 .stream().map(mapper::toResponse).toList();
	}

	@Override
	@Transactional
	public void delete(Long id) {
		DocumentStored document = documentRepository.findById(id)
				.orElseThrow(() -> new RuntimeException("Document not found: " + id));

		chunkRepository.deleteByDocumentId(id);

		jdbcTemplate.update(
				"DELETE FROM vector_store WHERE (metadata->>'documentId')::bigint = ?", id);

		try {
			Files.deleteIfExists(Paths.get(document.getFilePath()));
		} catch (Exception e) {
			log.warn("Could not delete file {}: {}", document.getFilePath(), e.getMessage());
		}

		documentRepository.deleteById(id);
		log.info("Document {} deleted (chunks, vectors and file removed)", id);
	}

	@Override
	public List<DocumentResponse> findAllDocuments() {
		return 	documentRepository.findAll()
	            .stream()
	            .map(mapper::toResponse)
	            .toList();
	
	}

	@Override
	public DocumentResponse upload(MultipartFile file, String title, Long organizationId, List<Long> areaIds, Long statusId,
			Long uploadedById) {
	
		 try {

			  // Validar que sea PDF
			    if (file.isEmpty()) {
			        throw new RuntimeException("File is empty");
			    }

			    String contentType = file.getContentType();
			    String originalName = file.getOriginalFilename();

			    if (contentType == null || !contentType.equals("application/pdf")) {
			        throw new RuntimeException("Only PDF files are allowed");
			    }

			    if (originalName != null && !originalName.toLowerCase().endsWith(".pdf")) {
			        throw new RuntimeException("File must have .pdf extension");
			    }

			    // Validar tamaño (ej: máximo 20MB)
			    long maxSize = 20 * 1024 * 1024;
			    if (file.getSize() > maxSize) {
			        throw new RuntimeException("File exceeds maximum size of 20MB");
			    }

			    // ... 
		       // carpeta uploads /documents

		        String uploadDir = "uploads/";

		        Files.createDirectories(Paths.get(uploadDir));

		        // nombre archivo

		        String fileName =
		                System.currentTimeMillis()
		                + "_"
		                + file.getOriginalFilename();

		        // path final

		        Path filePath =
		                Paths.get(uploadDir, fileName);

		        // guardar físico

		        Files.copy(file.getInputStream(), filePath);

		        // buscar relaciones

		        DocumentStatus status =
		                docStatusRepo.findById(statusId)
		                .orElseThrow(() ->
		                        new RuntimeException("Status not found"));

		        Set<Area> areas = resolveAreas(areaIds, organizationId);

		        Organization organization =
		                organizationRepo.findById(organizationId)
		                .orElseThrow(() ->
		                        new RuntimeException("Organization not found"));

		        User user =
		                userRepo.findById(uploadedById)
		                .orElseThrow(() ->
		                        new RuntimeException("User not found"));

		        // crear entidad

		        DocumentStored document =
		                DocumentStored.builder()
		                .title(title)
		                .fileName(fileName)
		                .mimeType(file.getContentType())
		                .fileSize(file.getSize())
		                .filePath(filePath.toString())
		                .status(status)
		                .areas(areas)
		                .organization(organization)
		                .uploadedBy(user)
		                .createdAt(LocalDateTime.now())
		                .uploadedAt(LocalDateTime.now())
		                .build();

		        DocumentStored saved =
		                documentRepository.save(document);
		        log.info("Document saved with id={}", saved.getId());

		        try {
		            ragService.ingestDocument(saved.getId());
		        } catch (RuntimeException ingestError) {
		            // ingestDocument es transaccional (no deja chunks a medias): sin esto quedaría
		            // un documento listado que el chat nunca puede usar.
		            documentRepository.deleteById(saved.getId());
		            Files.deleteIfExists(filePath);
		            throw ingestError;
		        }
		        log.info("RAG ingestion completed for documentId={}", saved.getId());

		        return mapper.toResponse(saved);

		    } catch (Exception e) {
		        log.error("Upload failed", e);
		        throw new RuntimeException("Upload failed", e);
		    }
		
	}

}
