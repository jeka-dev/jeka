FROM ubuntu
ARG UID=1001
ARG GID=1001

# Update the package list, install sudo, create a non-root user, and grant password-less sudo permissions
RUN apt update && \
    apt install -y sudo && \
    addgroup --gid $GID nonroot && \
    adduser --uid $UID --gid $GID --disabled-password --gecos "" nonroot && \
    echo 'nonroot ALL=(ALL) NOPASSWD: ALL' >> /etc/sudoers

RUN apt install -y curl  \
    && apt install -y unzip  \
    && apt install -y git

# Set the non-root user as the default user
USER nonroot

ARG CACHEBUST=1apt
WORKDIR /home/nonroot
# The build context is core/src/main/shell: this tests the script of the current sources
COPY jeka-update /tmp/jeka-update
RUN bash /tmp/jeka-update install check

