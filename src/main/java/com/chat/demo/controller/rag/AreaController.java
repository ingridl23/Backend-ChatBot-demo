package com.chat.demo.controller.rag;

import java.util.List;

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

import com.chat.demo.dto.AreaRequest;
import com.chat.demo.dto.AreaResponse;
import com.chat.demo.mapper.AreaMapper;
import com.chat.demo.model.Area;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.rag.AreaService;

import lombok.RequiredArgsConstructor;
import com.chat.demo.exception.ResourceNotFoundException;

@RestController
@RequestMapping("/api/areas")
@RequiredArgsConstructor
public class AreaController {

    private final AreaService areaServ;
    private final CurrentUserProvider currentUserProvider;
    private final AreaMapper areaMapper;

    private Area findOwnedOrThrow(Long id, Long callerOrganizationId) {
        Area area = areaServ.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Area not found"));
        if (!area.getOrganization().getId().equals(callerOrganizationId)) {
            throw new AccessDeniedException("Area does not belong to your organization");
        }
        return area;
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public AreaResponse createArea(@RequestBody AreaRequest request) {
        User caller = currentUserProvider.requireUser();
        Area area = Area.builder()
                .name(request.getName())
                .description(request.getDescription())
                .organization(caller.getOrganization())
                .build();
        return areaMapper.toResponse(areaServ.save(area));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public AreaResponse updateArea(@PathVariable Long id, @RequestBody AreaRequest request) {
        User caller = currentUserProvider.requireUser();
        findOwnedOrThrow(id, caller.getOrganization().getId());

        Area area = Area.builder()
                .name(request.getName())
                .description(request.getDescription())
                .build();
        return areaMapper.toResponse(areaServ.update(id, area));
    }

    // Áreas de la propia organización. El SUPER_ADMIN puede pedir las de otra con
    // organizationId (para asignar áreas a los documentos que carga en ella).
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','AREA_ADMIN','USER')")
    public List<AreaResponse> getAreas(
            @RequestParam(value = "organizationId", required = false) Long organizationId) {
        User caller = currentUserProvider.requireUser();
        Long targetOrganizationId = caller.getOrganization().getId();
        if (organizationId != null && !organizationId.equals(targetOrganizationId)) {
            if (!currentUserProvider.isSuperAdmin(caller)) {
                throw new AccessDeniedException("Organization does not belong to the authenticated user");
            }
            targetOrganizationId = organizationId;
        }
        return areaServ.findByOrganization(targetOrganizationId)
                .stream()
                .map(areaMapper::toResponse)
                .toList();
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','AREA_ADMIN','USER')")
    public AreaResponse getAreaById(@PathVariable Long id) {
        User caller = currentUserProvider.requireUser();
        Area area = findOwnedOrThrow(id, caller.getOrganization().getId());
        return areaMapper.toResponse(area);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public void deleteArea(@PathVariable Long id) {
        User caller = currentUserProvider.requireUser();
        findOwnedOrThrow(id, caller.getOrganization().getId());
        areaServ.delete(id);
    }
}
