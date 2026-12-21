package com.chat.demo.controller.rag;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.chat.demo.dto.DocumentRequest;
import com.chat.demo.dto.DocumentResponse;
import com.chat.demo.dto.VectorIndexStatusResponse;
import com.chat.demo.exception.ResourceNotFoundException;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.DocumentService;
import com.chat.demo.service.rag.RagService;
import com.chat.demo.service.rag.VectorIndexService;

import lombok.RequiredArgsConstructor;

/**
 * Lectura (todos los endpoints GET, vía isVisibleTo): ADMIN ve los documentos de su
 * organización; USER/AREA_ADMIN solo los globales y los de su área. El SUPER_ADMIN
 * (admin de Sistemas/cómputos) puede leer los de cualquier organización.
 * Escritura (subir, crear, editar, borrar, reindexar): exclusiva del SUPER_ADMIN, para
 * cualquier organización. ADMIN y AREA_ADMIN de cada organización quedan solo con lectura.
 */
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

	private static final Logger log = LoggerFactory.getLogger(DocumentController.class);
	private final DocumentService docServ;
	private final CurrentUserProvider currentUserProvider;
	private final RagService ragService;
	private final VectorIndexService vectorIndexService;

	// ADMIN y SUPER_ADMIN ven todos los documentos de la organización; USER y AREA_ADMIN
	// solo los globales (sin área) y los de su área, igual que el retrieval del chat.
	private boolean isAreaRestricted(User user) {
		return !currentUserProvider.isAdmin(user);
	}

	// Regla única de visibilidad para todas las lecturas: ningún endpoint confía en un id
	// que venga del cliente (path variable) sin pasar por acá.
	// - SUPER_ADMIN: documentos de cualquier organización.
	// - ADMIN: documentos de su organización.
	// - USER / AREA_ADMIN: de su organización, globales o asignados a su área. Sin área
	//   asignada, solo los globales (mismo criterio que RagServiceImpl.searchRelevantChunks).
	boolean isVisibleTo(DocumentResponse doc, User user) {
		if (currentUserProvider.isSuperAdmin(user)) {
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

	// Organización destino de una operación del SUPER_ADMIN: la indicada, o la propia si no
	// se indica ninguna.
	private Long targetOrganizationId(Long requestedOrganizationId, User user) {
		return requestedOrganizationId != null ? requestedOrganizationId : user.getOrganization().getId();
	}

	// Organización a la que pertenece un documento (el SUPER_ADMIN lo edita o borra en la
	// organización que sea). 404 si no existe.
	private Long documentOrganizationId(Long documentId) {
		return docServ.findById(documentId).stream()
				.findFirst()
				.map(DocumentResponse::getOrganizationId)
				.orElseThrow(() -> new ResourceNotFoundException("Document not found: " + documentId));
	}

	//crear o guardar una documentacion (solo metadata)

		  @PostMapping
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
	    public DocumentResponse documentSave(@RequestBody DocumentRequest request) {
	        User user = currentUserProvider.requireUser();
	        request.setOrganizationId(targetOrganizationId(request.getOrganizationId(), user));
	        request.setUploadedById(user.getId());
	        return docServ.save(request);
	    }

		// modificar una documentacion cargada (las áreas nuevas se validan contra la
		// organización del documento)

		 @PutMapping("/{id}")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		 public DocumentResponse documentUpdate (@PathVariable Long id,@RequestBody DocumentRequest request) {
			 return docServ.update(id, request, documentOrganizationId(id), null);
		 }

		 // buscar una documentacion por id

		 @GetMapping("/{id}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List<DocumentResponse> foundDocumentationById (@PathVariable Long id) {
			 User user = currentUserProvider.requireUser();
			 return scopedToCaller(docServ.findById(id), user);
		 }

		// buscar una documentacion por su titulo

		 @GetMapping("/title/{title}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByTitle (@PathVariable String title) {
			 User user = currentUserProvider.requireUser();
			 return scopedToCaller(docServ.findByTitle(title), user);
		 }

		 // obtener la documentacion por organizacion

		  @GetMapping("/organization/{organizationId}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List <DocumentResponse> foundDocumentationByOrganization (@PathVariable Long organizationId) {
			 User user = currentUserProvider.requireUser();
			 // El organizationId de la URL es un dato del cliente y puede modificarse:
			 // nunca se confía en él sin verificar que sea el de la propia organización
			 // (salvo el SUPER_ADMIN, que gestiona todas).
			 if (!currentUserProvider.isSuperAdmin(user) && !organizationId.equals(user.getOrganization().getId())) {
				 throw new AccessDeniedException("Organization does not belong to the authenticated user");
			 }
			 return scopedToCaller(docServ.findByOrganizationScoped(organizationId, queryAreaId(user)), user);
		 }

		 // obtener documentacion por area (oficinas o especialidades)

		  @GetMapping("/area/{areaId}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByArea (@PathVariable Long areaId) {
			 User user = currentUserProvider.requireUser();
			 return scopedToCaller(docServ.findByArea(areaId), user);
		 }

		 // obtener documentacion cargada por un usuario seleccionado

		  @GetMapping("/user/{id}")
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List<DocumentResponse> foundDocumentationByUser (@PathVariable Long id) {
			 User user = currentUserProvider.requireUser();
			 return scopedToCaller(docServ.findByUploadedBy(id), user);
		 }

		 // obtener las documentaciones de la propia organizacion

		 @GetMapping
		  @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
		 public List <DocumentResponse> getDocumentsAll() {
			 User user = currentUserProvider.requireUser();
			 return scopedToCaller(
					 docServ.findByOrganizationScoped(user.getOrganization().getId(), queryAreaId(user)), user);
		 }

		//eliminar una documentacion: solo Sistemas (SUPER_ADMIN), en cualquier organización

		  @DeleteMapping("/{id}")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public void deleteDocumentation(@PathVariable Long id) {
			  docServ.delete(id, documentOrganizationId(id), null);
		  }

		  // Regenera los embeddings de los documentos de una organización (la indicada o la
		  // propia) a partir de sus chunks guardados. Se usa una vez al activar
		  // app.rag.retrieval-mode=VECTOR (los documentos cargados en modo KEYWORD no tienen
		  // vectores) o al cambiar de modelo de embeddings. 409 si el modo vectorial está desactivado.
		  @PostMapping("/reindex-vectors")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public Map<String, Integer> reindexVectors(
				  @RequestParam(value = "organizationId", required = false) Long organizationId) {
			  User user = currentUserProvider.requireUser();
			  return Map.of("indexedChunks", ragService.reindexVectors(targetOrganizationId(organizationId, user)));
		  }

		  // Estado del índice semántico de una organización (la indicada o la propia), para que
		  // el panel muestre si hace falta reindexar con el endpoint de arriba.
		  @GetMapping("/vector-index-status")
		  @PreAuthorize("hasRole('SUPER_ADMIN')")
		  public VectorIndexStatusResponse vectorIndexStatus(
				  @RequestParam(value = "organizationId", required = false) Long organizationId) {
			  User user = currentUserProvider.requireUser();
			  return vectorIndexService.status(targetOrganizationId(organizationId, user));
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
		          @RequestParam(value = "organizationId", required = false) Long organizationId) {
			  User user = currentUserProvider.requireUser();
			  List<Long> effectiveAreaIds = areaIds == null ? List.of() : areaIds;
			  Long targetOrganizationId = targetOrganizationId(organizationId, user);
			  Long uploadedById = user.getId();

			  log.info("Upload request: title={}, organizationId={}, contentType={}", title, targetOrganizationId, filePath.getContentType());
			  // Tipo, extensión, magic bytes y tamaño se validan en DocumentService.upload().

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
