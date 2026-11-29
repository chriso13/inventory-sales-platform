#!/usr/bin/env bash
# Generates an RSA key pair for signing (private, auth-service only) and verifying (public, everyone) JWTs.
set -e
mkdir -p "$(dirname "$0")/../keys" && cd "$(dirname "$0")/../keys"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out private.pem
openssl rsa -pubout -in private.pem -out public.pem
echo "Keys written to $(pwd). DEV ONLY - use a secrets manager in production."
