#! /usr/bin/env bash

#######################################
# Runs docker compose with the base settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose() {
  docker compose -f docker-compose.yml "$@"
}

#######################################
# Runs docker compose with the local development settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_dev() {
  docker compose -f docker-compose.yml -f docker-compose.dev.yml "$@"
}

#######################################
# Runs docker compose with the local development and the keycloak oidc server settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_dev_keycloak() {
  docker compose -f docker-compose.yml -f docker-compose.keycloak.yml -f docker-compose.dev.yml "$@"
}

#######################################
# Runs docker compose with the prod image in a dev-like way.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_dev_with_prod() {
  docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod-dev.yml "$@"
}

#######################################
# Runs docker compose with the unit test settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_unit_test() {
  docker compose -f test-support/unit-test-docker-compose.yml "$@"
}

#######################################
# Picks the host ports for the unit test environment so that a worktree's test
# environment can start while another worktree's is running. For each port not
# set by the caller:
#   * If this project's civiform container exists, reuse the port it was
#     configured with. A different value would make compose recreate the
#     container and kill any sbt running in it.
#   * Otherwise, if another container already publishes the default port, use
#     0 so Docker picks a free one.
#   * Otherwise, leave it unset so the compose default applies.
# Globals:
#   COMPOSE_PROJECT_NAME
#   CIVIFORM_TEST_HTTP_HOST_PORT
#   CIVIFORM_TEST_DEBUG_HOST_PORT
#######################################
function docker::set_unit_test_host_ports() {
  docker::set_unit_test_host_port CIVIFORM_TEST_HTTP_HOST_PORT 9000 9100
  docker::set_unit_test_host_port CIVIFORM_TEST_DEBUG_HOST_PORT 8459 8459
}

#######################################
# Sets one unit test host port. See docker::set_unit_test_host_ports.
# Arguments:
#   1: name of the env var holding the host port
#   2: container port
#   3: default host port
#######################################
function docker::set_unit_test_host_port() {
  local var_name="$1"
  local container_port="$2"
  local default_host_port="$3"

  if [[ -n "${!var_name}" ]]; then
    return
  fi

  local server_container_name="${COMPOSE_PROJECT_NAME}-civiform-1"
  local configured_host_port
  configured_host_port="$(docker inspect \
    -f "{{range (index .HostConfig.PortBindings \"${container_port}/tcp\")}}{{.HostPort}}{{end}}" \
    "${server_container_name}" 2>/dev/null || true)"

  if [[ -n "${configured_host_port}" ]]; then
    export "${var_name}=${configured_host_port}"
  elif [[ -n "$(docker ps -q --filter "publish=${default_host_port}")" ]]; then
    echo "Host port ${default_host_port} is in use by another container, letting Docker pick one for ${var_name}"
    export "${var_name}=0"
  fi
}

#######################################
# Runs docker compose with the unit test local development settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_unit_test_dev() {
  docker compose \
    -f test-support/unit-test-docker-compose.yml \
    -f test-support/unit-test-docker-compose.dev.yml \
    "$@"
}

#######################################
# Runs docker compose with the browser test settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_browser_test() {
  docker compose \
    -f docker-compose.yml \
    -f browser-test/browser-test-compose.yml \
    "$@"
}

#######################################
# Runs docker compose with the browser test development settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_browser_test_dev() {
  docker compose \
    -f docker-compose.yml \
    -f browser-test/browser-test-compose.yml \
    -f browser-test/browser-test-compose.dev.yml \
    "$@"
}

#######################################
# Runs docker compose with the browser test local development settings.
# Arguments:
#   @: arguments for compose
#######################################
function docker::compose_browser_test_dev_local() {
  docker compose \
    -f docker-compose.yml \
    -f browser-test/browser-test-compose.yml \
    -f browser-test/browser-test-compose.dev.yml \
    -f browser-test/browser-test-compose.dev_local.yml \
    "$@"
}

#######################################
# Runs docker compose up to bring up the Python-based container
# needed for env-var-docs. Additionally, installs dependencies
# and installs (or updates, if the container is already running)
# the env-var-docs parser-package.
#######################################
function docker::compose_env_var_docs_up() {
  docker compose \
    -f env-var-docs/docker-compose.env-var-docs.yml \
    up -d
  docker exec civiform-vars-parser-package env-var-docs/update-container-parser-package
}

#######################################
# Runs docker compose down to tear down the civiform-vars-parser-package container.
#######################################
function docker::compose_env_var_docs_down() {
  docker compose \
    -f env-var-docs/docker-compose.env-var-docs.yml \
    down --remove-orphans
}

#######################################
# Executes a shell command in the running civiform-vars-parser-package
# container. Passes in a superset of environment variables used by the various
# env-var-docs commands. Before running the command, checks if parser-package
# has any updates, and if so, reinstalls the package.
# Arguments:
#   @: command to run
#######################################
function docker::run_env_var_docs_command() {
  docker exec civiform-vars-parser-package env-var-docs/update-container-parser-package

  # If we're running in a tty, use -t so we get pretty colors
  TTY_FLAG=""
  if [[ -t 0 ]]; then
    TTY_FLAG="-t"
  fi

  docker exec \
    ${TTY_FLAG} \
    -e APPLICATION_CONF_PATH="${APPLICATION_CONF_PATH:-server/conf/application.conf}" \
    -e ENV_VAR_DOCS_PATH="${ENV_VAR_DOCS_PATH:-server/conf/env-var-docs.json}" \
    -e LOCAL_OUTPUT="${LOCAL_OUTPUT:-true}" \
    -e RELEASE_VERSION="${RELEASE_VERSION}" \
    -e GITHUB_ACCESS_TOKEN="${GITHUB_ACCESS_TOKEN}" \
    -e TARGET_REPO="${TARGET_REPO}" \
    -e TARGET_PATH="${TARGET_PATH}" \
    civiform-vars-parser-package "$@"
}

#######################################
# Starts a bash shell in the civiform-shell container
#######################################
function docker::run_shell_container() {
  # Start up the "civiform" service with the shell overrides.
  # Use the compose project "civiform-shell".
  docker::compose_dev \
    --profile shell \
    up civiform-shell \
    --wait \
    -d
}

#######################################
# Executes a bash command in the running civiform-shell container
# Arguments:
#   @: command to run
#######################################
function docker::run_shell_command() {
  # Sends a command to the running "civiform-shell" container.
  docker::compose_dev \
    --profile shell \
    exec -it civiform-shell "$@"
}

#######################################
# Stops the civiform-shell container
#######################################
function docker::stop_shell_container() {
  # Stop the compose project "civiform-shell".
  docker::compose_dev \
    --profile shell \
    stop civiform-shell
}

#######################################
# Deletes the civiform-shell container
#######################################
function docker::remove_shell_container() {
  # Deletes the containers for the "civiform-shell" project.
  docker::compose_dev \
    --profile shell \
    down civiform-shell
}

#######################################
# Prints this checkout's compose project base name: the directory name plus
# a hash of the checkout's path, the name the Node commands in dev/ use
# (projectBaseName in dev/src/lib/docker.ts), so both find the same projects
# and two checkouts never share one.
#######################################
function docker::project_base_name() {
  local root
  root="$(cd "$(git rev-parse --show-toplevel)" && pwd -P)"
  printf '%s-%s\n' \
    "$(basename "${root}" | tr '[:upper:]' '[:lower:]' | tr -cd 'a-z0-9_-')" \
    "$(printf '%s' "${root}" | { sha256sum 2>/dev/null || shasum -a 256; } | cut -c1-6)"
}

#######################################
# Set COMPOSE_PROJECT_NAME and DOCKER_NETWORK_NAME to the network name used by
# the dev environment.
# Globals:
#   DOCKER_NETWORK_NAME
#   COMPOSE_PROJECT_NAME
#######################################
function docker::set_project_name_dev() {
  export COMPOSE_PROJECT_NAME="$(docker::project_base_name)"
  export DOCKER_NETWORK_NAME="${COMPOSE_PROJECT_NAME}_default"
}

#######################################
# Set COMPOSE_PROJECT_NAME and DOCKER_NETWORK_NAME to the network name used by
# the dev environment. Use a special project name for env-var-docs, since
# we run this from the civiform directory and want to have it be a separate
# project.
# Globals:
#   DOCKER_NETWORK_NAME
#   COMPOSE_PROJECT_NAME
#######################################
function docker::set_project_name_env_var_docs() {
  export COMPOSE_PROJECT_NAME="env-var-docs"
  export DOCKER_NETWORK_NAME="env-var-docs_default"
}

#######################################
# Set COMPOSE_PROJECT_NAME and DOCKER_NETWORK_NAME to the network name used by
# the browser tests.
# Globals:
#   DOCKER_NETWORK_NAME
#   COMPOSE_PROJECT_NAME
#######################################
function docker::set_project_name_browser_tests() {
  export COMPOSE_PROJECT_NAME="$(docker::project_base_name)-browser-test"
  export DOCKER_NETWORK_NAME="${COMPOSE_PROJECT_NAME}_default"
}

#######################################
# Set COMPOSE_PROJECT_NAME and DOCKER_NETWORK_NAME to the network name used by
# the unit tests.
# Globals:
#   DOCKER_NETWORK_NAME
#   COMPOSE_PROJECT_NAME
#######################################
function docker::set_project_name_unit_tests() {
  export COMPOSE_PROJECT_NAME="$(docker::project_base_name)-test-support"
  export DOCKER_NETWORK_NAME="${COMPOSE_PROJECT_NAME}_default"
}

#######################################
# Login to Docker Hub.
# Globals:
#   DOCKER_HUB_ACCESS_TOKEN
#   DOCKER_HUB_USERNAME
#######################################
function docker::do_dockerhub_login() {
  echo $DOCKER_HUB_ACCESS_TOKEN \
    | docker login \
      --username $DOCKER_HUB_USERNAME \
      --password-stdin docker.io
}

#######################################
# Runs sbt command inside dev civiform container. The container should be
# already running.
# Arguments:
#   1: The port to connect the debugger to
#   @: Optional sbt commands to run, one per argument. If none are passed sbt
#      starts in interactive shell mode.
# Globals:
#   COMPOSE_PROJECT_NAME
#######################################
function docker::dev_and_test_server_sbt_command() {

  local server_container_name="${COMPOSE_PROJECT_NAME}-civiform-1"
  local server_container_ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' $server_container_name)

  # -Dsbt.offline tells sbt to run in "offline" mode and not re-download dependancies.
  docker exec $(docker::interactive_flags) $server_container_name ./entrypoint.sh -jvm-debug "$server_container_ip:$1" -Dcom.sun.management.jmxremote -Dcom.sun.management.jmxremote.port=50000 -Dcom.sun.management.jmxremote.ssl=false -Dcom.sun.management.jmxremote.authenticate=false -Dcom.sun.management.jmxremote.rmi.port=50000 -Djava.rmi.server.hostname=0.0.0.0 -Dsbt.offline "${@:2}"
}

#######################################
# Prints the flags for docker run/exec to attach an interactive TTY, but only
# when stdin is a terminal. Requesting a TTY without one fails with "the input
# device is not a TTY" (e.g. in CI or when run by an agent or another script).
#######################################
function docker::interactive_flags() {
  if [[ -t 0 ]]; then
    echo "-it"
  fi
}

#######################################
# Tail the application log inside the prod civiform container.
#######################################
function docker::tail_prod_civiform_log() {
  local server_container_name="${COMPOSE_PROJECT_NAME}-civiform-1"
  docker exec -it $server_container_name bin/bash -c "tail -F /civiform-server-0.0.1/logs/application.log 2>/dev/null"
}
