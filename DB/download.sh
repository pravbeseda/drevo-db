#!/bin/bash
set -e

curl -fLO https://drevo-info.ru/drevo2.tar.gz
# bzip2 despite its name: no -z, tar detects the format.
tar -xf drevo2.tar.gz
rm -f drevo2.tar.gz

echo "Done."
