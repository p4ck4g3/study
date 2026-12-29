# Lab image. The packages are installed at build time (the only step that uses the network);
# reproduce.sh then runs the container with --network none.
FROM python@sha256:6d1ef73b35eb9aa9e2e268517bc82e2e8ec7a74dbac397b46c70b020331084d0
# python:3.14-slim (3.14.11)
ARG HYPERCORN=0.18.0
WORKDIR /lab
COPY deps.txt hypercorn-${HYPERCORN}.txt /lab/
RUN pip install --no-cache-dir --only-binary :all: --require-hashes -r hypercorn-${HYPERCORN}.txt
COPY app.py attack.py /lab/
USER nobody
