package com.chat.demo.service.rag;

import java.util.List;
//import java.util.List;

import org.springframework.web.multipart.MultipartFile;

import com.chat.demo.dto.DocumentRequest;
import com.chat.demo.dto.DocumentResponse;


public interface DocumentService {
	
	    DocumentResponse save(DocumentRequest document);

	    // callerAreaId == null significa admin general (sin restricción de área)
	    // Solo el SUPER_ADMIN modifica documentos (de cualquier organización); la
	    // autorización se aplica en DocumentController.
	    DocumentResponse update(Long id, DocumentRequest document);

	    List<DocumentResponse> findById(Long id);

	    List<DocumentResponse> findByTitle(String title);

	    List<DocumentResponse> findByOrganization(Long organizationId);

	    // callerAreaId == null significa admin general (sin restricción de área); si no,
	    // devuelve solo los documentos del área del caller y los globales (sin área asignada).
	    List<DocumentResponse> findByOrganizationScoped(Long organizationId, Long callerAreaId);

	    List<DocumentResponse> findByArea(Long areaId);

	    List<DocumentResponse> findByUploadedBy(Long userId);

	    void delete(Long id);
	    
	    List<DocumentResponse> findAllDocuments();
	    
	    DocumentResponse upload(
	            MultipartFile file,
	            String title,
	            Long organizationId,
	            List<Long> areaIds,
	            Long statusId,
	            Long uploadedById
	    );

}
