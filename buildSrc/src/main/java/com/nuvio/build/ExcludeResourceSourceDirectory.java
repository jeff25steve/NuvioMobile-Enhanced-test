package com.nuvio.build;

import java.io.Serializable;
import java.nio.file.Path;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.specs.Spec;

/** Restricts only the original generator tree, not the new output or handwritten sources. */
public final class ExcludeResourceSourceDirectory implements Spec<FileTreeElement>, Serializable {
    private static final long serialVersionUID=1L;
    private final String originalRoot;
    public ExcludeResourceSourceDirectory(String originalRoot){
        this.originalRoot=Path.of(originalRoot).toAbsolutePath().normalize().toString();
    }
    @Override public boolean isSatisfiedBy(FileTreeElement element){
        return element.getFile().toPath().toAbsolutePath().normalize().startsWith(Path.of(originalRoot));
    }
}
