package com.chat.demo.controller.rag;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;

import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;

import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.multipart.MultipartFile;

import com.chat.demo.dto.DocumentRequest;
import com.chat.demo.dto.DocumentResponse;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;

import com.chat.demo.service.rag.DocumentService;
import com.chat.demo.service.rag.RagService;

import lombok.RequiredArgsConstructor;

/**
 * Lectura (todos los endpoints GET, vía isVisibleTo): ADMIN ve los documentos de su
 * organización; USER/AREA_ADMIN solo los globales y los de su área. El SUPER_ADMIN
 * (admin de Sistemas/cómputos) puede leer los de cualquier organización.
 * Escritura (subir, crear, editar, borrar): exclusiva del SUPER_ADMIN, para cualquier
 * organización. ADMIN y AREA_ADMIN de cada organización quedan solo con lectura.
 */
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

	private static final Logger log = LoggerFactory.getLogger(DocumentController.class);
	private final DocumentService docServ;
	private final RagService ragService;

	private User currentUser(Authentication authentication) {
		CustomUserDetails userDetails = (CustomUserDetails) authentication.getPrincipal();
		User user = userDetails.getUser();
		if (user.getOrganization() == null) {
			throw new RuntimeException("Authenticated user has no organization assigned");
		}
		return user;
	}

	private boolean hasRole(User user, String roleName) {
		return user.getRoles().stream().anyMatch(r -> roleName.equals(r.getName()));
	}

	private boolean isSuperAdmin(User user) {
		return hasRole(user, "SUPER_ADMIN");
	}

	// ADMIN y SUPER_ADMIN ven todos los documentos de la organización; USER y AREA_ADMIN
	// solo los globales (sin área) y los de su área, igual que el retrieval del chat.
	private boolean isAreaRestricted(User user) {
		return !hasRole(user, "ADMIN") && !isSuperAdmin(user);
	}

	// Regla única de visibilidad para todas las lecturas: ningún endpoint confía en un id
	// que venga del cliente (path variable) sin pasar por acá.
	// - SUPER_ADMIN: documentos de cualquier organización.
	// - ADMIN: documentos de su organización.
	// - USER / AREA_ADMIN: de su organización, globales o asignados a su área. Sin área
	//   asignada, solo los globales (mismo criterio que RagServiceImpl.searchRelevantChunks).
	private boolean isVisibleTo(DocumentResponse doc, User user) {
		if (isSuperAdmin(user)) {
			return true;
		}
		if (!user.getOrganization().getId().equals(doc.getOrganizationId())) {
			return false;
		}
		if (!isAreaRestricted(user)) {
			return true;
		}
		List<Long> areaIds = doc.getAreaIds();
		boolean global = areaIds == null || areaIds.isEmpty();
		return global || (user.getArea() != null && areaIds.contains(user.getArea().getId()));
	}

	private List<DocumentResponse> scopedToCaller(List<DocumentResponse> docs, User user) {
		return docs.stream()
				.filter(d -> isVisibleTo(d, user))
				.toList();
	}

	// Pre-filtro en la query (por área) cuando el caller tiene área; el resto lo resuelve
	// scopedToCaller. null = sin filtro de área en la query.
	private Long queryAreaId(User user) {
		return isAreaRestricted(user) && user.getArea() != null ? user.getArea().getId() : null;
	}

	// Organización destino de un documento que carga el SUPER_ADMIN: la indicada, o la
	// propia si no se indica ninguna.
	private Long targetOrganizationId(Long requestedOrganizationId, User user) {
		return requestedOrganizationId != null ? requestedOrganizationId : user.getOrganization().getId();
	}

	//crear o guardar una documentacion

		  @PostMapping
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
	    public DocumentResponse documentSave(@RequestBody DocumentRequest request, Authentication authentication) {
	        User user = currentUser(authentication);
	        request.setOrganizationId(targetOrganizationId(request.getOrganizationId(), user));
	        request.setUploadedById(user.getId());
	        return docServ.save(request);
	    }

		// modificar una documentacion cargada

		 @PutMapping("/{id}")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		 public DocumentResponse documentUpdate (@PathVariable Long id,@RequestBody DocumentRequest request) {
			 return docServ.update(id, request);
		 }

		 // buscar una documentacion por id

		 @GetMapping("/{id}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List<DocumentResponse> foundDocumentationById (@PathVariable Long id, Authentication authentication) {
			 User user = currentUser(authentication);
			 return scopedToCaller(docServ.findById(id), user);
		 }

		// buscar una documentacion por su titulo

		 @GetMapping("/title/{title}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByTitle (@PathVariable String title, Authentication authentication) {
			 User user = currentUser(authentication);
			 return scopedToCaller(docServ.findByTitle(title), user);
		 }

		 // obtener la documentacion por organizacion

		  @GetMapping("/organization/{organizationId}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List <DocumentResponse> foundDocumentationByOrganization (@PathVariable Long organizationId, Authentication authentication) {
			 User user = currentUser(authentication);
			 // El organizationId de la URL es un dato del cliente y puede modificarse:
			 // nunca se confía en él sin verificar que sea el de la propia organización
			 // (salvo el SUPER_ADMIN, que gestiona todas).
			 if (!isSuperAdmin(user) && !organizationId.equals(user.getOrganization().getId())) {
				 throw new AccessDeniedException("Organization does not belong to the authenticated user");
			 }
			 return scopedToCaller(docServ.findByOrganizationScoped(organizationId, queryAreaId(user)), user);
		 }

		 // obtener documentacion por area (oficinas o especialidades)

		  @GetMapping("/area/{areaId}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByArea (@PathVariable Long areaId, Authentication authentication) {
			 User user = currentUser(authentication);
			 return scopedToCaller(docServ.findByArea(areaId), user);
		 }

		 // obtener documentacion cargada por un usuario seleccionado

		  @GetMapping("/user/{id}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByUser (@PathVariable Long id, Authentication authentication) {
			 User user = currentUser(authentication);
			 return scopedToCaller(docServ.findByUploadedBy(id), user);
		 }

		 // obtener las documentaciones de la propia organizacion

		 @GetMapping
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN','SUPER_ADMIN')")
		 public List <DocumentResponse> getDocumentsAll(Authentication authentication) {
			 User user = currentUser(authentication);
			 return scopedToCaller(
					 docServ.findByOrganizationScoped(user.getOrganization().getId(), queryAreaId(user)), user);
		 }

		//eliminar una documentacion

		  @DeleteMapping("/{id}")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public void deleteDocumentation(@PathVariable Long id) {
			  docServ.delete(id);
		  }

		  // Regenera los embeddings de todos los documentos a partir de sus chunks guardados.
		  // Se usa una vez al activar app.rag.retrieval-mode=VECTOR (los documentos cargados en
		  // modo KEYWORD no tienen vectores) o al cambiar de modelo de embeddings.
		  @PostMapping("/reindex-vectors")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public ResponseEntity<Map<String, Object>> reindexVectors() {
			  try {
				  return ResponseEntity.ok(Map.of("indexedChunks", ragService.reindexVectors()));
			  } catch (IllegalStateException e) {
				  return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
						  "status", HttpStatus.CONFLICT.value(),
						  "error", e.getMessage()));
			  }
		  }

		  // subir un PDF. organizationId es opcional: si no se indica, el documento queda
		  // en la organización del SUPER_ADMIN que lo sube.

		  @PostMapping("/upload")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public DocumentResponse uploadDocument(
		          @RequestParam("filePath") MultipartFile filePath,
		          @RequestParam("title") String title,
		          @RequestParam(value = "areaIds", required = false) List<Long> areaIds,
		          @RequestParam("statusId") Long statusId,
		          @RequestParam(value = "organizationId", required = false) Long organizationId,
		          Authentication authentication
		  ) {
			  User user = currentUser(authentication);
			  List<Long> effectiveAreaIds = areaIds == null ? List.of() : areaIds;
			  Long targetOrganizationId = targetOrganizationId(organizationId, user);
			  Long uploadedById = user.getId();

			  log.info("Upload request: title={}, organizationId={}, contentType={}", title, targetOrganizationId, filePath.getContentType());

			  if (!"application/pdf".equals(filePath.getContentType())) {
				    throw new RuntimeException("Only PDF files allowed, received: " + filePath.getContentType());
				}

			  if (filePath.getSize() > 10_000_000) {
				    throw new RuntimeException("File too large");
				}

		      return docServ.upload(
		              filePath,
		              title,
		              targetOrganizationId,
		              effectiveAreaIds,
		              statusId,
		              uploadedById
		      );
		  }
}
