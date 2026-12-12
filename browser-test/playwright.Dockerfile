# syntax=docker/dockerfile:1@sha256:572cebbc2b15e6f84c077742952674889cb63cd5e9b80abdffcbe587b6f19183
FROM ubuntu:26.04@sha256:a8417def3fc37c2d8cf513fe69ef871d415a45a27847779fae461c5047710edd

RUN apt-get update -y && \
    apt-get install -y ca-certificates curl gnupg && \
    # Add nodejs to repo
    curl -fsSL https://deb.nodesource.com/gpgkey/nodesource-repo.gpg.key | gpg --dearmor -o /etc/apt/keyrings/nodesource.gpg && \
    echo "deb [signed-by=/etc/apt/keyrings/nodesource.gpg] https://deb.nodesource.com/node_24.x nodistro main" | tee /etc/apt/sources.list.d/nodesource.list && \
    # Cleanup packages and update the repos
    apt-get update && \
    # Install the packages
    apt-get install -y nodejs fonts-ubuntu && \
    # node 24 bundles npm 11; engines/engine-strict require npm >= 12
    npm install -g npm@^12 && \
    # Smoke tests
    node --version && \
    npm --version && \
    npx --yes playwright@latest install-deps chromium && \
    # remove useless files from the current layer
    rm -rf /var/lib/apt/lists/* && \
    rm -rf /var/lib/apt/lists.d/* && \
    apt-get autoremove && \
    apt-get clean && \
    apt-get autoclean

ENV PROJECT_DIR=/usr/src/civiform-browser-tests
ENV npm_config_audit=false
ENV npm_config_fund=false
ENV PLAYWRIGHT_SKIP_BROWSER_GC=1

WORKDIR $PROJECT_DIR

# Copy the node (npm) package files (package.json and package-lock.json)
# and save them to the npm cache.
# Do this before the rest of the server code, so they don't
# get re-downloaded every time code changes.
COPY package.json package-lock.json ${PROJECT_DIR}/

# Install npm dependencies and Playwright browsers (without --with-deps)
RUN npm ci --no-audit --no-fund --quiet && \
    cat package.json package-lock.json | sha256sum | cut -d ' ' -f 1 > node_modules/.package-files.sha256 && \
    npx playwright install chromium

COPY . ${PROJECT_DIR}

ENTRYPOINT ["/bin/bash"]

CMD ["/usr/src/civiform-browser-tests/bin/wait_for_server_start_and_run_tests.sh"]

# Save build results to anonymous volumes for reuse
VOLUME ["/usr/src/civiform-browser-tests/node_modules"]
VOLUME ["/usr/src/civiform-browser-tests"]

# Symlink the fonts config
# This is to solve https://github.com/civiform/civiform/issues/3225. It forces
# `fc-match` to pick a font that contains bold styles for the `system-ui`
# generic font family.
ENV FONTCONFIG_DIR=/root/.config/fontconfig
RUN mkdir -p ${FONTCONFIG_DIR} && \
    ln -s ${PROJECT_DIR}/fonts.conf ${FONTCONFIG_DIR}/fonts.conf

