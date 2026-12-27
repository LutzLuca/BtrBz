package com.github.lutzluca.btrbz.data.neu;

import org.jspecify.annotations.Nullable;

/** Source and MIT license attribution metadata for data extracted from NotEnoughUpdates-REPO. */
public record NeuAttribution(
    String repository,
    String license,
    String commit,
    String licenseText
) {

    public static final String REPOSITORY = "NotEnoughUpdates/NotEnoughUpdates-REPO";
    public static final String REPOSITORY_URL = "https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO";
    public static final String LICENSE = "MIT";

    public static final String DEFAULT_LICENSE_TEXT = """
        MIT License

        Copyright (c) 2020 Moulberry

        Permission is hereby granted, free of charge, to any person obtaining a copy
        of this software and associated documentation files (the "Software"), to deal
        in the Software without restriction, including without limitation the rights
        to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
        copies of the Software, and to permit persons to whom the Software is
        furnished to do so, subject to the following conditions:

        The above copyright notice and this permission notice shall be included in all
        copies or substantial portions of the Software.

        THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
        IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
        FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
        AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
        LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
        OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
        SOFTWARE.""";

    public NeuAttribution {
        if (repository == null || repository.isBlank()) {
            throw new IllegalArgumentException("repository must not be blank");
        }
        if (license == null || license.isBlank()) {
            throw new IllegalArgumentException("license must not be blank");
        }
        if (commit == null || commit.isBlank()) {
            throw new IllegalArgumentException("commit must not be blank");
        }
        repository = repository.trim();
        license = license.trim();
        commit = commit.trim();
        licenseText = licenseText == null || licenseText.isBlank()
            ? DEFAULT_LICENSE_TEXT
            : licenseText.trim();
    }

    public static NeuAttribution forCommit(String commit, @Nullable String licenseText) {
        return new NeuAttribution(REPOSITORY, LICENSE, commit,
            licenseText == null ? DEFAULT_LICENSE_TEXT : licenseText);
    }
}
