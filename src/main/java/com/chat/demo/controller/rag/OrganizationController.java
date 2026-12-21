package com.chat.demo.controller.rag;

import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import com.chat.demo.dto.BrandingFile;
import com.chat.demo.dto.OrganizationRequest;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.OrganizationService;

import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

@RestController
@RequestMapping("/api/organizations")
@RequiredArgsConstructor
public class OrganizationController {

    private final OrganizationService orgServ;
    private final CurrentUserProvider currentUserProvider;

    // Un ADMIN/USER solo puede leer o modificar la organización a la que pertenece.
    private void assertOwnership(Long id, Long callerOrganizationId) {
        if (!callerOrganizationId.equals(id)) {
            throw new AccessDeniedException("Organization does not belong to the authenticated user");
        }
    }

    // Alta de organizaciones: solo el SUPER_ADMIN (gestión de la plataforma). Un ADMIN edita
    // los datos y el branding de la suya.
    @PostMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public OrganizationRequest saveOrganization(@RequestBody OrganizationRequest org) {
        return orgServ.save(org);
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public OrganizationRequest updateOrganization(@PathVariable Long id, @RequestBody OrganizationRequest org) {
        User caller = currentUserProvider.requireUser();
        assertOwnership(id, caller.getOrganization().getId());
        return orgServ.update(id, org);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public OrganizationRequest getOrganizationById(@PathVariable Long id) {
        User caller = currentUserProvider.requireUser();
        assertOwnership(id, caller.getOrganization().getId());
        return orgServ.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
    }

    @GetMapping("/name/{name}")
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public OrganizationRequest getOrganizationByName(@PathVariable String name) {
        User caller = currentUserProvider.requireUser();
        if (!name.equals(caller.getOrganization().getName())) {
            throw new AccessDeniedException("Organization does not belong to the authenticated user");
        }
        return orgServ.findByName(name)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
    }

    @GetMapping("/domain/{domain}")
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public OrganizationRequest getOrganizationByDomain(@PathVariable String domain) {
        User caller = currentUserProvider.requireUser();
        if (!domain.equals(caller.getOrganization().getDomain())) {
            throw new AccessDeniedException("Organization does not belong to the authenticated user");
        }
        return orgServ.findByDomain(domain)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
    }

    // El SUPER_ADMIN (Sistemas) ve todas las organizaciones (las necesita para elegir a cuál
    // cargarle documentos); el resto, únicamente la propia.
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','USER','AREA_ADMIN')")
    public List<OrganizationRequest> getOrganizations() {
        User caller = currentUserProvider.requireUser();
        if (currentUserProvider.isSuperAdmin(caller)) {
            return orgServ.findAll();
        }
        return orgServ.findById(caller.getOrganization().getId())
                .map(List::of)
                .orElse(List.of());
    }

    // Baja de organizaciones: solo el SUPER_ADMIN, para cualquier organización.
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public void deleteOrganization(@PathVariable Long id) {
        orgServ.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Organization not found"));
        orgServ.delete(id);
    }

    @PostMapping("/{id}/logo")
    @PreAuthorize("hasRole('ADMIN')")
    public OrganizationRequest uploadLogo(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        User caller = currentUserProvider.requireUser();
        assertOwnership(id, caller.getOrganization().getId());
        return orgServ.uploadLogo(id, file);
    }

    @PostMapping("/{id}/favicon")
    @PreAuthorize("hasRole('ADMIN')")
    public OrganizationRequest uploadFavicon(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        User caller = currentUserProvider.requireUser();
        assertOwnership(id, caller.getOrganization().getId());
        return orgServ.uploadFavicon(id, file);
    }

    // Sin @PreAuthorize a propósito: el navegador carga <img>/<link rel="icon"> sin mandar
    // el JWT, así que estos dos endpoints tienen que ser públicos (ver el permitAll específico
    // en SecurityConfig). No exponen nada sensible, solo la imagen de marca de la organización.
    @GetMapping("/{id}/logo")
    public ResponseEntity<byte[]> getLogo(@PathVariable Long id) {
        return orgServ.loadLogo(id)
                .map(OrganizationController::brandingResponse)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{id}/favicon")
    public ResponseEntity<byte[]> getFavicon(@PathVariable Long id) {
        return orgServ.loadFavicon(id)
                .map(OrganizationController::brandingResponse)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // Ícono del bot en el chat: mismas reglas que el logo (subida ADMIN de la organización, lectura pública).
    @PostMapping("/{id}/avatar")
    @PreAuthorize("hasRole('ADMIN')")
    public OrganizationRequest uploadAvatar(@PathVariable Long id, @RequestParam("file") MultipartFile file) {
        User caller = currentUserProvider.requireUser();
        assertOwnership(id, caller.getOrganization().getId());
        return orgServ.uploadAvatar(id, file);
    }

    @GetMapping("/{id}/avatar")
    public ResponseEntity<byte[]> getAvatar(@PathVariable Long id) {
        return orgServ.loadAvatar(id)
                .map(OrganizationController::brandingResponse)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    // Defensa en profundidad para archivos subidos por usuarios y servidos desde el dominio
    // de la API: nosniff impide que el navegador "adivine" otro tipo (p. ej. HTML), y la CSP
    // con sandbox bloquea scripts si alguien abre la URL directamente. No afecta su uso en
    // <img> o <link rel="icon">.
    private static ResponseEntity<byte[]> brandingResponse(BrandingFile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; sandbox")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(file.content());
    }
}
