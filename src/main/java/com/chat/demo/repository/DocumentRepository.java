package com.chat.demo.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.chat.demo.model.DocumentStored;


public interface DocumentRepository extends JpaRepository<DocumentStored, Long>{

	    Optional<DocumentStored>findByTitle(String title);

	    List<DocumentStored> findByOrganizationId(Long organizationId);

	    Optional<DocumentStored> findByIdAndOrganizationId(Long id, Long organizationId);

	    List<DocumentStored> findByAreasId(Long areaId);

	    List<DocumentStored> findByUploadedById(Long userId);

	    // Documentos del área del caller o globales (sin área asignada) — mismo criterio que
	    // usa el retrieval del chat (ver DocumentChunkRepository.findByOrganizationAndAreaOrGlobal).
	    @Query("""
	        SELECT d FROM DocumentStored d
	        WHERE d.organization.id = :organizationId
	          AND ( d.areas IS EMPTY
	                OR EXISTS (SELECT a FROM d.areas a WHERE a.id = :areaId) )
	        """)
	    List<DocumentStored> findByOrganizationAndAreaOrGlobal(
	            @Param("organizationId") Long organizationId,
	            @Param("areaId") Long areaId);

	    // Ids de los documentos que el chat puede usar para un usuario: los mismos criterios que
	    // arriba. El retrieval vectorial filtra por estos ids, así el permiso por área sale
	    // siempre de la base y no de una copia en los metadatos de vector_store.
	    @Query("""
	        SELECT d.id FROM DocumentStored d
	        WHERE d.organization.id = :organizationId
	          AND ( d.areas IS EMPTY
	                OR EXISTS (SELECT a FROM d.areas a WHERE a.id = :areaId) )
	        """)
	    List<Long> findIdsByOrganizationAndAreaOrGlobal(
	            @Param("organizationId") Long organizationId,
	            @Param("areaId") Long areaId);

	    // Solo documentos globales (para usuarios sin área asignada).
	    @Query("""
	        SELECT d.id FROM DocumentStored d
	        WHERE d.organization.id = :organizationId
	          AND d.areas IS EMPTY
	        """)
	    List<Long> findIdsByOrganizationGlobalOnly(@Param("organizationId") Long organizationId);

	    // Filas de vector_store (no es una entidad JPA) que pertenecen a estos documentos. El
	    // retrieval vectorial lo usa para distinguir "ningún chunk pasó el umbral de similitud"
	    // de "estos documentos no están indexados" (índice vacío tras la V4, falta reindexar).
	    @Query(value = """
	        SELECT count(*) FROM vector_store
	        WHERE (metadata->>'documentId')::bigint IN (:documentIds)
	        """, nativeQuery = true)
	    long countIndexedChunks(@Param("documentIds") List<Long> documentIds);

}