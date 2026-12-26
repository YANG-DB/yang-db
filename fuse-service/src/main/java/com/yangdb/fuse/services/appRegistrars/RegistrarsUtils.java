package com.yangdb.fuse.services.appRegistrars;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yangdb.fuse.dispatcher.resource.CursorInterruptedException;
import com.yangdb.fuse.model.resourceInfo.CursorResourceInfo;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import com.yangdb.fuse.model.resourceInfo.PageResourceInfo;
import com.yangdb.fuse.model.resourceInfo.QueryResourceInfo;
import com.yangdb.fuse.model.results.CsvQueryResult;
import com.yangdb.fuse.model.results.TextContent;
import com.yangdb.fuse.model.transport.ContentResponse;
import com.yangdb.fuse.services.controllers.StandardQueryController;
import org.jooby.*;

import java.io.File;
import java.io.FileWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class RegistrarsUtils {

    public static final String APPLICATION_JSON = "application/json";
    public static final String APPLICATION_OCTET_STREAM = "application/octet-stream";
    public static final String TEXT_CSV = "text/csv";
    public static final String IMAGE_SVG_XML = "image/svg+xml";
    //json fast serializer
    public static ObjectMapper mapper = new ObjectMapper();

    private static final List<String> FORMATS = Arrays.asList(APPLICATION_JSON, APPLICATION_OCTET_STREAM, TEXT_CSV, IMAGE_SVG_XML);

    /**
     * The response format the client asked for: the first supported media type the Accept header names explicitly,
     * in the client's order of preference. Wildcards (a missing Accept header, curl's default {@code *}{@code /*},
     * {@code text/*}) never select a download format: they get JSON.
     */
    static String requestedFormat(Request req) {
        for (MediaType accepted : req.accept()) {
            if (!"*".equals(accepted.type()) && !"*".equals(accepted.subtype()) && FORMATS.contains(accepted.name())) {
                return accepted.name();
            }
        }
        return APPLICATION_JSON;
    }

    /**
     * result is projected according to mime type (see {@link #requestedFormat(Request)})
     *
     * @param req
     * @param res
     * @param response
     * @return
     * @throws Throwable
     */
    public static void with(Request req, Response res, ContentResponse<Object> response) throws Throwable {
        if (response.getData() instanceof FuseError) {
            //return error (log)
            // Q39: a refused query is the caller's error (400), Q53: a refused traversal budget 422, anything else is the server's (500)
            res.status(Status.valueOf(StandardQueryController.refusalStatus(response.getData(),
                    com.yangdb.fuse.model.transport.Status.INTERNAL_SERVER_ERROR).getStatus()));
            res.type(MediaType.json);
            res.send(response);
            return;
        }

        String format = requestedFormat(req);
        //write content as temp file
        if (APPLICATION_OCTET_STREAM.equals(format)) {
            res.type(MediaType.octetstream);
            File tempFile = Files.createTempFile(response.getRequestId(), "-suffix").toFile();
            FileWriter writer = new FileWriter(tempFile);
            writer.write(response.getData().toString());
            writer.close();
            tempFile.deleteOnExit();
            res.status(response.status().getStatus());
            //has to be last
            res.download(tempFile);
        } else if (TEXT_CSV.equals(format)) {
            res.type(MediaType.text);
            String now = Instant.now().toString();
            File tempFile = Files.createTempFile("csv_" + now, ".csv").toFile();

            QueryResourceInfo queryResourceInfo = (QueryResourceInfo) response.getData();
            if (!queryResourceInfo.getCursorResourceInfos().isEmpty() && !queryResourceInfo.getCursorResourceInfos().get(0).getPageResourceInfos().isEmpty()) {
                //get only the data content from the page resource
                Object element = ((queryResourceInfo).getCursorResourceInfos().get(0)).getPageResourceInfos().get(0).getData();
                String content = element.toString();
                if (element instanceof TextContent) {
                    content = ((TextContent) element).content();
                }
                Files.write(tempFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
                tempFile.deleteOnExit();
                res.status(response.status().getStatus());
                //has to be last
                res.download(tempFile);
            }
        } else if (APPLICATION_JSON.equals(format)) {
            res.type(MediaType.json);
            res.status(response.status().getStatus());
        } else if (IMAGE_SVG_XML.equals(format)) {
            ((File) response.getData()).deleteOnExit();
            res.status(response.status().getStatus());
            //has to be last
            res.download((File) response.getData());
        }

        //default response
        res.status(response.status().getStatus());
        res.type(MediaType.json);
        res.send(response);
    }

    /**
     * a page answer; F35.3b: with a {@code Retry-After} header (seconds) when another engine task holds the cursor for
     * now. The page route carries the refusal as its exception, nextPageData as the error of its data.
     */
    static Result withRetryAfter(ContentResponse<?> response) {
        final Result result = Results.with(response, response.status().getStatus());
        final FuseError error = response.getData() instanceof QueryResourceInfo ? ((QueryResourceInfo) response.getData()).getError() : null;
        final Long seconds = response.getError() instanceof CursorInterruptedException ?
                ((CursorInterruptedException) response.getError()).getRetryAfterSeconds() :
                error == null ? null : error.getRetryAfterSeconds();
        return seconds == null ? result : result.header("Retry-After", seconds);
    }

    protected static Result withImg(Request req, Response res, ContentResponse<File> response) throws Throwable {
        //write content as temp file
        if (req.accepts(IMAGE_SVG_XML).isPresent()) {
            res.download(response.getData());
            res.status(response.status().getStatus());
            response.getData().deleteOnExit();
        }
        return Results.with(response, response.status().getStatus());
    }


}
