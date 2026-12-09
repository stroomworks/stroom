/*
 * Copyright 2026 Crown Copyright
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package stroom.explorer.impl;

import stroom.cluster.lock.api.ClusterLockService;
import stroom.docref.DocRef;
import stroom.explorer.shared.PermissionInheritance;
import stroom.security.api.DocumentPermissionService;
import stroom.security.api.SecurityContext;
import stroom.security.api.exception.AuthenticationException;
import stroom.security.shared.DocumentPermission;
import stroom.util.shared.UserRef;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/// Tests the permissions a created document is given, by whoever creates it.
@ExtendWith(MockitoExtension.class)
class TestExplorerNodeServiceImpl {

    private static final DocRef FOLDER = new DocRef("Folder", "folder-1", "Learned");
    private static final DocRef DOC = new DocRef("XSLT", "xslt-1", "learned-xsltFilter");

    @Mock
    private ExplorerTreeDao explorerTreeDao;
    @Mock
    private DocumentPermissionService documentPermissionService;
    @Mock
    private SecurityContext securityContext;
    @Mock
    private ClusterLockService clusterLockService;

    private ExplorerNodeServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ExplorerNodeServiceImpl(explorerTreeDao, documentPermissionService, securityContext,
                clusterLockService);
    }

    @Test
    void aDocumentAPersonCreatesIsTheirsAndInheritsItsFolders() {
        final UserRef person = UserRef.builder().uuid("user-1").subjectId("alice").build();
        when(securityContext.getUserRef()).thenReturn(person);
        runsAsProcessingUser();

        service.createNode(DOC, FOLDER, PermissionInheritance.DESTINATION);

        verify(documentPermissionService).setPermission(DOC, person, DocumentPermission.OWNER);
        verify(documentPermissionService).addDocumentPermissions(FOLDER, DOC);
    }

    @Test
    void aDocumentTheProcessingUserCreatesHasNoOwnerButInheritsItsFolders() {
        // The processing user has no stroom user account, so it cannot be the owner. Before, the refusal
        // was thrown before the folder's permissions were copied, and the document got none at all
        when(securityContext.getUserRef()).thenThrow(new AuthenticationException("no stroom user account"));
        when(securityContext.isProcessingUser()).thenReturn(true);

        service.createNode(DOC, FOLDER, PermissionInheritance.DESTINATION);

        verify(documentPermissionService, never()).setPermission(any(), any(), any());
        verify(documentPermissionService).addDocumentPermissions(FOLDER, DOC);
        verify(explorerTreeDao).addChild(any(), any());
    }

    @Test
    void anIdentityThatIsNeitherAPersonNorTheProcessingUserAddsNoPermissions() {
        // An authentication failure is not turned into a document with inherited permissions
        when(securityContext.getUserRef()).thenThrow(new AuthenticationException("no stroom user account"));
        when(securityContext.isProcessingUser()).thenReturn(false);

        service.createNode(DOC, FOLDER, PermissionInheritance.DESTINATION);

        verify(documentPermissionService, never()).addDocumentPermissions(any(), any());
        verify(documentPermissionService, never()).setPermission(any(), any(), any());
    }

    private void runsAsProcessingUser() {
        doAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        }).when(securityContext).asProcessingUser(any(Runnable.class));
    }
}
