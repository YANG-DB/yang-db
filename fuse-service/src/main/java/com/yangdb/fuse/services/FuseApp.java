package com.yangdb.fuse.services;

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

/*-
 *
 * fuse-service
 * %%
 * Copyright (C) 2016 - 2019 yangdb   ------ www.yangdb.org ------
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
 *
 */

import com.codahale.metrics.MetricRegistry;
import com.codahale.metrics.jvm.GarbageCollectorMetricSet;
import com.codahale.metrics.jvm.MemoryUsageGaugeSet;
import com.codahale.metrics.jvm.ThreadStatesGaugeSet;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigValue;
import com.yangdb.fuse.dispatcher.urlSupplier.AppUrlSupplier;
import com.yangdb.fuse.epb.plan.statistics.Statistics;
import com.yangdb.fuse.extension.YangDbExtension;
import com.yangdb.fuse.logging.StatusReportedJob;
import com.yangdb.fuse.executor.resource.SystemIndexApiKeyStore;
import com.yangdb.fuse.services.appRegistrars.*;
import com.yangdb.fuse.services.auth.AuthFilter;
import com.yangdb.fuse.services.auth.AuthSettings;
import com.yangdb.fuse.services.auth.Authenticator;
import com.yangdb.fuse.services.extensions.YangDbExtensions;
import javaslang.Tuple2;
import org.jooby.Jooby;
import org.jooby.MediaType;
import org.jooby.RequestLogger;
import org.jooby.Results;
import org.jooby.caffeine.CaffeineCache;
import org.jooby.handlers.AssetHandler;
import org.jooby.metrics.Metrics;
import org.jooby.quartz.Quartz;
import org.jooby.scanner.Scanner;
import org.reflections.Reflections;

import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.yangdb.fuse.services.FuseUtils.loadConfig;


@SuppressWarnings({"unchecked", "rawtypes"})
public class FuseApp extends Jooby {
    //region Consructors
    public FuseApp(AppUrlSupplier localUrlSupplier) {
        //the access log first, so refused requests are logged too (it writes no Authorization header: AuthFilterTest)
        use("*", new RequestLogger(AuthFilter::accessLogUser).extended());

        //API authentication (F1a): declared before every other route, so it guards all of them, the routes of modules
        //(Metrics' /sys/*) and extensions included; off unless fuse.auth.enabled = true
        AuthFilter auth = new AuthFilter();
        use("*", "*", auth);

        use(new Scanner());
        //metrics statistics
        MetricRegistry metricRegistry = new MetricRegistry();
        bind(metricRegistry);

        // Timer example:
        use(new Metrics(metricRegistry)
                .request()
                .threadDump()
                .ping()
                .metric("memory", new MemoryUsageGaugeSet())
                .metric("threads", new ThreadStatesGaugeSet())
                .metric("gc", new GarbageCollectorMetricSet()));

        use(use(new CaffeineCache<Tuple2<String, List<String>>, List<Statistics.BucketInfo>>() {}));
        // API docs: Swagger UI 5 over the distribution's OpenAPI 3.1 spec (swagger.json: the old address)
        get("swagger", () -> Results.ok(SwaggerUiPage.html()).type(MediaType.html));
        assets(SwaggerUiPage.UI + "**", SwaggerUiPage.WEBJAR + "{0}");
        get("swagger/openapi.json", () -> Results.redirect(SwaggerUiPage.SPEC));
        get("swagger/swagger.json", () -> Results.redirect(SwaggerUiPage.SPEC));
        get("redocly/redocly", () -> Results.redirect("/public/assets/redocly/redocly.html"));
        // opensearch bigDesk support (
        get("bigdesk", () -> Results.redirect("/public/assets/bigdesk/index.html"));
        get("queryBuilder/sparql", () -> Results.redirect("/public/assets/query/sparql/index.html"));
        get("queryBuilder/graphql", () -> Results.redirect("/public/assets/query/graphql/index.html"));
        get("queryBuilder/cypher", () -> Results.redirect("/public/assets/query/cypher/index.html"));

        //internal quarts reporting job scheduler
        use(new Quartz().with(StatusReportedJob.class));

        //CORS headers: CorsAppRegistrar, below, sets them on every answer, errors included (fuse.cors.origins). Jooby's own
        //CorsHandler is not installed since F1a: it echoed any request's Origin with Allow-Credentials: true, which
        //would let every site send a browser's credentials once authentication is on
        //expose html assets
        assets("public/**",new AssetHandler(Paths.get("public")));
        assets("/assets/**");
        assets("public/assets/**");
        assets("public/assets/samples/**");
        assets("public/assets/lib/**");

        new LoggingJacksonRendererRegistrar(metricRegistry).register(this, localUrlSupplier);
        new BeforeAfterAppRegistrar().register(this, localUrlSupplier);
        new CorsAppRegistrar().register(this, localUrlSupplier);
        new HomeAppRegistrar().register(this, localUrlSupplier);
        new HealthAppRegistrar().register(this, localUrlSupplier);
        new MetricsAppRegistrar().register(this, localUrlSupplier);
        new AuthAppRegistrar(auth).register(this, localUrlSupplier);

        //extensions on the classpath (META-INF/services/com.yangdb.fuse.extension.YangDbExtension): their Guice modules
        List<YangDbExtension> extensions = YangDbExtensions.load(FuseApp.class.getClassLoader());
        YangDbExtensions.installModules(this, extensions);

        //dynamically load AppControllerRegistrar that comply with com.yangdb.fuse.services package and derive from AppControllerRegistrarBase
        Set<Class<?>> registered = additionalRegistrars(this, localUrlSupplier);

        //the extensions' route registrars, except those the package scan already registered
        YangDbExtensions.registerRoutes(this, localUrlSupplier, extensions, registered);

        //generic /query/:lang routes for every registered query language: last, since they also match fixed paths
        new QueryLanguageRoutesRegistrar().register(this, localUrlSupplier);

        //callbacks
        //the authentication settings are read and checked at start (a bad one stops the engine); registered here, not
        //beside the filter, because the use(use(CaffeineCache)) above copies this app's start callbacks into themselves
        onStart(registry -> auth.start(new Authenticator(AuthSettings.from(registry.require(Config.class)),
                () -> registry.require(SystemIndexApiKeyStore.class))));
        onStop(() -> System.out.println("Stopping YangDb app..."));
        onStart(() -> System.out.println("Starting YangDb app..."));
        onStarted(() -> System.out.println("YangDB Started on http://localhost:8888/"));
    }

    /**
     * dynamically load AppControllerRegistrar that comply with com.yangdb.fuse.services package and derive from AppControllerRegistrarBase
     *
     * @param fuseApp
     * @param localUrlSupplier
     * @return the registrar classes it registered
     */
    private Set<Class<?>> additionalRegistrars(FuseApp fuseApp, AppUrlSupplier localUrlSupplier) {
        Set<Class<?>> registered = new HashSet<>();
        Reflections reflections = new Reflections(FuseApp.class.getPackage().getName());
        Set<Class<? extends AppControllerRegistrarBase>> allClasses = reflections.getSubTypesOf(AppControllerRegistrarBase.class);
        allClasses.forEach(clazz -> {
            try {
                clazz.getConstructor().newInstance().register(fuseApp, localUrlSupplier);
                registered.add(clazz);
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            } catch (InstantiationException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            }
        });
        return registered;
    }
    //endregion


    //region Public Methods
    public FuseApp conf(File file, String activeProfile, Tuple2<String, ConfigValue>... values) {
        Config config = loadConfig(file, activeProfile, values);
        super.use(config);
        return this;
    }

    public FuseApp conf(Config config) {
        super.use(config);
        return this;
    }

    //endregion
}
