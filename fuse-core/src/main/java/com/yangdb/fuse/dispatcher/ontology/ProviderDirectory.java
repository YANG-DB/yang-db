package com.yangdb.fuse.dispatcher.ontology;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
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
import com.yangdb.fuse.model.resourceInfo.FuseError;
import javaslang.collection.Stream;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang3.StringUtils;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The directory that {@link DirectoryOntologyProvider} or {@link DirectoryIndexProvider} reads at startup and writes to:
 * one file per ontology, found by the ontology it holds, not by its name.
 */
class ProviderDirectory {
    /** reads one file, and answers the ontology it is for, or null when the file is not one of the provider's */
    interface FileReader {
        String read(File file) throws IOException;
    }

    //region Constructors
    /**
     * @param dirName relative to the working directory, else a classpath resource
     * @param content what the files hold, for the error messages
     * @param suffix  what follows the ontology's name in the name of a new file; its extension selects the files to read
     */
    ProviderDirectory(String dirName, String content, String suffix) throws URISyntaxException {
        String currentDir = System.getProperty("user.dir");

        File dir = new File(Paths.get(currentDir, dirName).toString());
        if (!dir.exists()) {
            dir = new File(Thread.currentThread().getContextClassLoader().getResource(dirName).toURI());
        }
        this.dir = dir;
        this.content = content;
        this.suffix = suffix;
    }
    //endregion

    //region Package Methods
    /** reads the files in the order of their names; one that can't be read stops startup, naming the file */
    void readAll(FileReader reader) {
        Stream.of(dir.listFiles() == null ? new File[0] : dir.listFiles())
                // hidden: macOS writes a binary ._x.conf next to each x.conf on some drives, also next to those store() writes
                .filter(file -> FilenameUtils.getExtension(file.getName()).equals(FilenameUtils.getExtension(suffix)) && !file.isHidden())
                .sorted()
                .forEach(file -> {
                    try {
                        String ontology = reader.read(file);
                        if (ontology != null) {
                            this.files.put(ontology, file);
                        } else {
                            this.others.add(file);
                        }
                    } catch (IOException | NullPointerException e) {
                        // a null list ("properties": null) is valid JSON, and fails only when the list is read
                        String message = "Error reading " + content + " ";
                        throw new FuseError.FuseErrorException(message, e, new FuseError(message, file.getName()));
                    }
                });
    }

    /** written to a temporary file, then renamed over the ontology's file: startup never reads half a file */
    void store(String ontology, ObjectMapper mapper, Object value) {
        File file = this.files.containsKey(ontology) ? this.files.get(ontology) : newFile(ontology);
        Path temp = Paths.get(file.getPath() + ".tmp");
        try {
            try {
                mapper.writeValue(temp.toFile(), value);
                Files.move(temp, file.toPath(), StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed writing the " + content + " file of [" + ontology + "]", e);
        }
        this.files.put(ontology, file);
    }
    //endregion

    //region Private Methods
    /** the file of an ontology that has none yet; a file of that name that holds something else is left alone */
    private File newFile(String ontology) {
        if (ontology == null || ontology.trim().isEmpty() || ontology.startsWith(".") || ontology.matches("(?s).*[/\\\\\\x00].*")) {
            String message = content + ": the ontology must have a name with no \"/\" or \"\\\" that doesn't start with \".\", not \"" + ontology + "\"";
            throw new FuseError.FuseErrorException(message, new FuseError.Refusal(StringUtils.capitalize(content) + " error", message));
        }
        File file = new File(this.dir, ontology + suffix);
        for (int i = 2; this.files.containsValue(file) || this.others.contains(file); i++) {
            file = new File(this.dir, ontology + FilenameUtils.getBaseName(suffix) + "-" + i + "." + FilenameUtils.getExtension(suffix));
        }
        return file;
    }
    //endregion

    //region Fields
    private final File dir;
    private final String content;
    private final String suffix;
    /** the file each ontology was read from or written to */
    private final Map<String, File> files = new HashMap<>();
    /** the files the reader skipped */
    private final Set<File> others = new HashSet<>();
    //endregion
}
