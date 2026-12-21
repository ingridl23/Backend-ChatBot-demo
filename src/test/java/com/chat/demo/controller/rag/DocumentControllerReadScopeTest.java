package com.chat.demo.controller.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import com.chat.demo.dto.DocumentResponse;
import com.chat.demo.model.Area;
import com.chat.demo.model.Organization;
import com.chat.demo.model.Role;
import com.chat.demo.model.User;
import com.chat.demo.security.CurrentUserProvider;
import com.chat.demo.service.auth.CustomUserDetails;
import com.chat.demo.service.rag.DocumentService;
import com.chat.demo.service.rag.RagService;
import com.chat.demo.service.rag.VectorIndexService;

@ExtendWith(MockitoExtension.class)
class DocumentControllerReadScopeTest {

    private static final long ORG = 1L;
    private static final long OTHER_ORG = 2L;
    private static final long AREA = 10L;
    private static final long OTHER_AREA = 20L;

    @Mock DocumentService docServ;
    @Mock RagService ragService;
    @Mock VectorIndexService vectorIndexService;
    @Spy CurrentUserProvider currentUserProvider = new CurrentUserProvider();
    @InjectMocks DocumentController controller;

    // Documentos de prueba: global, del área del usuario, de otra área, y de otra organización
    private final DocumentResponse global = doc(1L, ORG, List.of());
    private final DocumentResponse ownArea = doc(2L, ORG, List.of(AREA));
    private final DocumentResponse otherArea = doc(3L, ORG, List.of(OTHER_AREA));
    private final DocumentResponse otherOrg = doc(4L, OTHER_ORG, List.of());
    private final List<DocumentResponse> all = List.of(global, ownArea, otherArea, otherOrg);

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    private static DocumentResponse doc(Long id, Long organizationId, List<Long> areaIds) {
        DocumentResponse d = new DocumentResponse();
        d.setId(id);
        d.setOrganizationId(organizationId);
        d.setAreaIds(areaIds);
        return d;
    }

    // Deja autenticado a un usuario de ORG con el rol y el área indicados.
    private static void loginAs(String role, Long areaId) {
        User user = User.builder()
                .id(99L)
                .organization(Organization.builder().id(ORG).build())
                .area(areaId == null ? null : Area.builder().id(areaId).build())
                .roles(Set.of(Role.builder().name(role).permissions(Set.of()).build()))
                .build();
        CustomUserDetails details = new CustomUserDetails(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(details, null, details.getAuthorities()));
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
        loginAs("USER", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t"))).containsExactly(1L, 2L);
        assertThat(controller.foundDocumentationByArea(OTHER_AREA)).isEmpty();
        assertThat(controller.foundDocumentationById(3L)).isEmpty();
        assertThat(ids(controller.foundDocumentationByUser(5L))).containsExactly(1L, 2L);
    }

    @Test
    void areaAdminIsRestrictedLikeUser() {
        when(docServ.findByTitle("t")).thenReturn(all);
        loginAs("AREA_ADMIN", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t"))).containsExactly(1L, 2L);
    }

    @Test
    void userWithoutAreaSeesOnlyGlobalDocumentsInsteadOfFailing() {
        when(docServ.findByOrganizationScoped(eq(ORG), isNull())).thenReturn(List.of(global, ownArea, otherArea));
        when(docServ.findByTitle("t")).thenReturn(all);
        loginAs("USER", null);

        assertThat(ids(controller.getDocumentsAll())).containsExactly(1L);
        assertThat(ids(controller.foundDocumentationByTitle("t"))).containsExactly(1L);
    }

    @Test
    void userListUsesAreaQueryAndKeepsOnlyVisibleDocuments() {
        when(docServ.findByOrganizationScoped(ORG, AREA)).thenReturn(List.of(global, ownArea));
        loginAs("USER", AREA);

        assertThat(ids(controller.getDocumentsAll())).containsExactly(1L, 2L);
    }

    @Test
    void adminSeesEveryAreaOfOwnOrganizationButNotOtherOrganizations() {
        when(docServ.findByTitle("t")).thenReturn(all);
        loginAs("ADMIN", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t"))).containsExactly(1L, 2L, 3L);
    }

    @Test
    void superAdminSeesEveryOrganization() {
        when(docServ.findByTitle("t")).thenReturn(all);
        when(docServ.findByOrganizationScoped(eq(OTHER_ORG), any())).thenReturn(List.of(otherOrg));
        loginAs("SUPER_ADMIN", AREA);

        assertThat(ids(controller.foundDocumentationByTitle("t"))).containsExactly(1L, 2L, 3L, 4L);
        assertThat(ids(controller.foundDocumentationByOrganization(OTHER_ORG))).containsExactly(4L);
    }

    @Test
    void superAdminDeletesInTheDocumentsOrganization() {
        when(docServ.findById(4L)).thenReturn(List.of(otherOrg));
        loginAs("SUPER_ADMIN", AREA);

        controller.deleteDocumentation(4L);

        org.mockito.Mockito.verify(docServ).delete(4L, OTHER_ORG, null);
    }
}
