package com.yangdb.fuse.services.controllers;


/*-
 * #%L
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2019 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.typesafe.config.ConfigFactory;
import com.yangdb.fuse.dispatcher.driver.InternalsDriver;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.services.auth.ConfigRedaction;
import org.junit.Assert;
import org.junit.Test;
import org.mockito.Mockito;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

public class StandardInternalsControllerConfigTest {
    @Test
    @SuppressWarnings("unchecked")
    public void testConfigIsAnsweredWithItsValuesAndSecretsRedacted() {
        InternalsDriver driver = Mockito.mock(InternalsDriver.class);
        Mockito.when(driver.getConfig()).thenReturn(Optional.of(ConfigFactory.parseString(
                "application.port = 8888\nopensearch.hosts = [ opensearch ]\nfuse.auth.users = [ { name = admin, passwordHash = h } ]")));
        StandardInternalsController controller = new StandardInternalsController(driver, null, Collections.emptySet());

        ContentResponse<Map> response = controller.getConfig();
        Map<String, Object> data = response.getData();
        Assert.assertEquals(8888, ((Map<String, Object>) data.get("application")).get("port"));
        Assert.assertEquals(Collections.singletonList("opensearch"), ((Map<String, Object>) data.get("opensearch")).get("hosts"));
        Map<String, Object> admin = (Map<String, Object>) ((java.util.List<?>) ((Map<String, Object>)
                ((Map<String, Object>) data.get("fuse")).get("auth")).get("users")).get(0);
        Assert.assertEquals("admin", admin.get("name"));
        Assert.assertEquals(ConfigRedaction.REDACTED, admin.get("passwordHash"));
    }
}
