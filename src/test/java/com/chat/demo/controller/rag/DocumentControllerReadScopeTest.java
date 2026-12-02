package com.chat.demo.controller.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import com.chat.demo.dto.DocumentResponse;
import com.chat.demo.model.Area;
import com.chat.demo.model.Organization;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.DocumentService;

@ExtendWith(MockitoExtension.class)
class DocumentControllerReadScopeTest {

    private static final long ORG = 1L;
    private static final long OTHER_ORG = 2L;
    private static final long AREA = 10L;
    private static final long OTHER_AREA = 20L;

    @Mock DocumentService docServ;
    @InjectMocks DocumentController controller;

    // Documentos de prueba: global, del área del usuario, de otra área, y de otra organización
    private final DocumentResponse global = doc(1L, ORG, List.of());
    private final DocumentResponse ownArea = doc(2L, ORG, List.of(AREA));
    private final DocumentResponse otherArea = doc(3L, ORG, List.of(OTHER_AREA));
    private final DocumentResponse otherOrg = doc(4L, OTHER_ORG, List.of());
    private final List<DocumentResponse> all = List.of(global, ownArea, otherArea, otherOrg);

    private static DocumentResponse doc(Long id, Long organizationId, List<Long> areaIds) {
        DocumentResponse d = new DocumentResponse();
        d.setId(id);
        d.setOrganizationId(organizationId);
        d.setAreaIds(areaIds);
        return d;
    }

    private static Authentication auth(String role, Long areaId) {
        User user = User.builder()
                .id(99L)
                .organization(Organization.builder().id(ORG).build())
                .area(areaId == null ? null : Area.builder().id(areaId).build())
                .roles(Set.of(Role.builder().name(role).permissions(Set.of()).build()))
                .build();
        CustomUserDetails details = new CustomUserDetails(user);
        return new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities());
    }

    private List<Long> ids(List<DocumentResponse> docs) {
        return docs.stream().map(DocumentResponse::getId).toList();
    }

    @Test
    void userSeesOnlyGlobalAndOwnAreaOnLookupEndpoints() {
        when(docServ.findByTitle("t")).thenReturn(all);
        when(docServ.findByArea(OTHER_AREA)).thenReturn(List.of(otherArea));
        when(docServ.findById(3L)).thenReturn(List.of(otherArea));
        when(docServ.findByUploadedBy(anyLong())).thenReturn(all);
        Authentication user = auth("USER", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t", user))).containsExactly(1L, 2L);
        assertThat(controller.foundDocumentationByArea(OTHER_AREA, user)).isEmpty();
        assertThat(controller.foundDocumentationById(3L, user)).isEmpty();
        assertThat(ids(controller.foundDocumentationByUser(5L, user))).containsExactly(1L, 2L);
    }

    @Test
    void areaAdminIsRestrictedLikeUser() {
        when(docServ.findByTitle("t")).thenReturn(all);

        assertThat(ids(controller.foundDocumentationByTitle("t", auth("AREA_ADMIN", AREA))))
                .containsExactly(1L, 2L);
    }

    @Test
    void userWithoutAreaSeesOnlyGlobalDocumentsInsteadOfFailing() {
        when(docServ.findByOrganizationScoped(eq(ORG), isNull())).thenReturn(List.of(global, ownArea, otherArea));
        when(docServ.findByTitle("t")).thenReturn(all);
        Authentication user = auth("USER", null);

        assertThat(ids(controller.getDocumentsAll(user))).containsExactly(1L);
        assertThat(ids(controller.foundDocumentationByTitle("t", user))).containsExactly(1L);
    }

    @Test
    void userListUsesAreaQueryAndKeepsOnlyVisibleDocuments() {
        when(docServ.findByOrganizationScoped(ORG, AREA)).thenReturn(List.of(global, ownArea));

        assertThat(ids(controller.getDocumentsAll(auth("USER", AREA)))).containsExactly(1L, 2L);
    }

    @Test
    void adminSeesEveryAreaOfOwnOrganizationButNotOtherOrganizations() {
        when(docServ.findByTitle("t")).thenReturn(all);

        assertThat(ids(controller.foundDocumentationByTitle("t", auth("ADMIN", AREA))))
                .containsExactly(1L, 2L, 3L);
    }

    @Test
    void superAdminSeesEveryOrganization() {
        when(docServ.findByTitle("t")).thenReturn(all);
        when(docServ.findByOrganizationScoped(eq(OTHER_ORG), any())).thenReturn(List.of(otherOrg));
        Authentication superAdmin = auth("SUPER_ADMIN", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t", superAdmin))).containsExactly(1L, 2L, 3L, 4L);
        assertThat(ids(controller.foundDocumentationByOrganization(OTHER_ORG, superAdmin))).containsExactly(4L);
    }
}
