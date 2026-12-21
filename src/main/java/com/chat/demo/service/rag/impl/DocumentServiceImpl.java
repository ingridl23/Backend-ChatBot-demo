package com.chat.demo.service.rag.impl;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.util.unit.DataSize;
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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.exception.ApiException;
import com.chat.demo.exception.BadRequestException;

@Service
@RequiredArgsConstructor
public class DocumentServiceImpl implements DocumentService {

	private static final Logger log = LoggerFactory.getLogger(DocumentServiceImpl.class);
	private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

	// Directorio donde se guardan los PDFs (por defecto "uploads", relativo al working dir).
	@Value("${app.storage.documents-path:uploads}")
	private String documentsPath;

	// Mismo límite que el multipart de Spring, para tener una única fuente de verdad.
	@Value("${spring.servlet.multipart.max-file-size:10MB}")
	private DataSize maxFileSize;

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
	            .orElseThrow(() -> new ResourceNotFoundException("Status not found"));

	    Set<Area> areas = resolveAreas(document.getAreaIds(), document.getOrganizationId());

	    Organization organization = organizationRepo
	            .findById(document.getOrganizationId())
	            .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

	    User user = userRepo.findById(document.getUploadedById())
	            .orElseThrow(() -> new ResourceNotFoundException("User not found"));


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
	public DocumentResponse update(Long id, DocumentRequest document, Long callerOrganizationId, Long callerAreaId) {

	    DocumentStored existing = documentRepository.findByIdAndOrganizationId(id, callerOrganizationId)
	            .orElseThrow(() ->
	                    new ResourceNotFoundException("Document not found"));

	    assertAreaOwnership(existing, callerAreaId);

	    existing.setTitle(document.getTitle());
	    existing.setFileSize(document.getFileSize());
	    existing.setFileName(document.getFileName());
	    existing.setMimeType(document.getMimeType());

	    // STATUS

	    if (document.getStatusId() != null) {

	        DocumentStatus docStatus =
	                docStatusRepo.findById(document.getStatusId())
	                .orElseThrow(() ->
	                        new ResourceNotFoundException("Document status not found"));

	        existing.setStatus(docStatus);
	    }

	    // AREAS

	    if (document.getAreaIds() != null) {
	        existing.setAreas(resolveAreas(document.getAreaIds(), callerOrganizationId));
	    }

	    DocumentStored saved =
	            documentRepository.save(existing);

	    return mapper.toResponse(saved);
	}

	// callerAreaId == null (admin general) => sin restricción. Si no, el documento debe
	// tener asignada esa área explícitamente (un AREA_ADMIN no puede tocar documentos
	// globales ni de otras áreas).
	private void assertAreaOwnership(DocumentStored document, Long callerAreaId) {
	    if (callerAreaId == null) {
	        return;
	    }
	    boolean owns = document.getAreas() != null
	            && document.getAreas().stream().anyMatch(a -> a.getId().equals(callerAreaId));
	    if (!owns) {
	        throw new AccessDeniedException("AREA_ADMIN cannot modify a document outside their area");
	    }
	}

	// Las áreas deben existir y pertenecer a la organización del documento: un id de área
	// de otra organización se rechaza igual que uno inexistente.
	private Set<Area> resolveAreas(List<Long> areaIds, Long organizationId) {
	    if (areaIds == null || areaIds.isEmpty()) {
	        return new HashSet<>();
	    }
	    Set<Area> areas = new HashSet<>(areaRepo.findAllById(areaIds));
	    if (areas.size() != new HashSet<>(areaIds).size()) {
	        throw new BadRequestException("One or more areaIds not found");
	    }
	    boolean foreignArea = areas.stream()
	            .anyMatch(a -> a.getOrganization() == null || !a.getOrganization().getId().equals(organizationId));
	    if (foreignArea) {
	        throw new AccessDeniedException("One or more areas do not belong to the organization");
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
	public void delete(Long id, Long callerOrganizationId, Long callerAreaId) {
		DocumentStored document = documentRepository.findByIdAndOrganizationId(id, callerOrganizationId)
				.orElseThrow(() -> new ResourceNotFoundException("Document not found: " + id));

		assertAreaOwnership(document, callerAreaId);

		chunkRepository.deleteByDocumentId(id);

		jdbcTemplate.update(
				"DELETE FROM vector_store WHERE (metadata->>'documentId')::bigint = ?", id);

		try {
			deleteStoredFile(document.getFilePath());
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

		// Validaciones antes de tocar el disco.
		if (file == null || file.isEmpty()) {
			throw new BadRequestException("File is empty");
		}
		if (!"application/pdf".equals(file.getContentType())) {
			throw new BadRequestException("Only PDF files are allowed, received: " + file.getContentType());
		}
		String originalName = file.getOriginalFilename();
		if (originalName == null || !originalName.toLowerCase().endsWith(".pdf")) {
			throw new BadRequestException("File must have .pdf extension");
		}
		if (file.getSize() > maxFileSize.toBytes()) {
			throw new BadRequestException("File exceeds maximum size of " + maxFileSize.toMegabytes() + "MB");
		}
		assertPdfMagicBytes(file);

		// El nombre en disco es siempre un UUID generado acá: el nombre original del cliente
		// nunca forma parte de la ruta (evita path traversal tipo "../../x.pdf").
		Path storageDir = storageDir();
		Path filePath = storageDir.resolve(UUID.randomUUID() + ".pdf").normalize();
		if (!filePath.startsWith(storageDir)) {
			throw new IllegalStateException("Resolved file path escapes the storage directory");
		}

		DocumentStored saved = null;
		try {
			Files.createDirectories(storageDir);
			try (InputStream in = file.getInputStream()) {
				Files.copy(in, filePath);
			}

			DocumentStatus status = docStatusRepo.findById(statusId)
					.orElseThrow(() -> new ResourceNotFoundException("Status not found"));

			Set<Area> areas = resolveAreas(areaIds, organizationId);

			Organization organization = organizationRepo.findById(organizationId)
					.orElseThrow(() -> new ResourceNotFoundException("Organization not found"));

			User user = userRepo.findById(uploadedById)
					.orElseThrow(() -> new ResourceNotFoundException("User not found"));

			DocumentStored document = DocumentStored.builder()
					.title(title)
					// Solo informativo (se muestra y va a la metadata del RAG); no se usa como ruta.
					.fileName(sanitizeDisplayName(originalName))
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

			saved = documentRepository.save(document);
			log.info("Document saved with id={}", saved.getId());

			ragService.ingestDocument(saved.getId());
			log.info("RAG ingestion completed for documentId={}", saved.getId());

			return mapper.toResponse(saved);

		} catch (Exception e) {
			// No dejar archivos huérfanos en disco si falla la persistencia o la ingesta.
			// ingestDocument es transaccional (no deja chunks a medias): si falló, también se
			// borra la fila del documento, que si no quedaría listada sin que el chat pueda usarla.
			if (saved != null) {
				try {
					documentRepository.deleteById(saved.getId());
				} catch (RuntimeException cleanupError) {
					log.warn("Could not delete document {} after failed ingestion: {}", saved.getId(),
							cleanupError.getMessage());
				}
			}
			try {
				Files.deleteIfExists(filePath);
			} catch (IOException cleanupError) {
				log.warn("Could not clean up {} after failed upload: {}", filePath, cleanupError.getMessage());
			}
			// Errores de dominio (404/400) y de permisos (403) llegan tal cual al cliente.
			if (e instanceof ApiException || e instanceof AccessDeniedException) {
				throw (RuntimeException) e;
			}
			log.error("Upload failed", e);
			throw new RuntimeException("Upload failed", e);
		}
	}

	// Solo borra archivos que estén dentro del directorio de almacenamiento.
	private void deleteStoredFile(String storedPath) throws IOException {
		if (storedPath == null) {
			return;
		}
		Path path = Paths.get(storedPath).toAbsolutePath().normalize();
		if (!path.startsWith(storageDir())) {
			log.warn("Refusing to delete file outside storage directory: {}", storedPath);
			return;
		}
		Files.deleteIfExists(path);
	}

	private Path storageDir() {
		return Paths.get(documentsPath).toAbsolutePath().normalize();
	}

	// Un PDF real empieza con "%PDF-"; el Content-Type y la extensión los controla el cliente.
	private void assertPdfMagicBytes(MultipartFile file) {
		byte[] header = new byte[PDF_MAGIC.length];
		try (InputStream in = file.getInputStream()) {
			int read = in.readNBytes(header, 0, header.length);
			if (read != header.length || !Arrays.equals(header, PDF_MAGIC)) {
				throw new BadRequestException("File content is not a valid PDF");
			}
		} catch (IOException e) {
			throw new RuntimeException("Could not read uploaded file", e);
		}
	}

	// Deja solo el último segmento del nombre y caracteres seguros, con un largo acotado.
	private String sanitizeDisplayName(String originalName) {
		String name = originalName.replace('\\', '/');
		name = name.substring(name.lastIndexOf('/') + 1);
		name = name.replaceAll("[^\\p{L}\\p{N}._ -]", "_");
		return name.length() > 200 ? name.substring(name.length() - 200) : name;
	}

}
