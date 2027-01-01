#!/usr/bin/env bash
set -euo pipefail
case "${1:-}" in
  v75) soc=57 ;;
  v79) soc=69 ;;
  v81) soc=87 ;;
  *) echo 'Usage: ./convert.sh v75|v79|v81 [checkpoint.safetensors] [--check]' >&2; exit 2 ;;
esac
target=$1
root=$(cd "$(dirname "$0")" && pwd)
work=${WAI_WORK:-"$root/work"}
mkdir -p "$work" "$root/exports"
work=$(realpath "$work")
ckpt=${2:-"$work/waiNSFWIllustrious_v150.safetensors"}
sha=befc694a296f75e996488ebf9f9db8a1493bd059b6e704b975829e87d5aeb4fa
url=https://huggingface.co/LarryAIDraw/waiNSFWIllustrious_v150/resolve/d16e26df7bcb98b8ac3cd1bb957f366722a690c8/waiNSFWIllustrious_v150.safetensors
kitsha=ee7a62f9ea65cd8d8ce6d80b06e137ca9ccf3a2501a8ff4d9498f1c8fc1b98e7
kiturl=https://huggingface.co/AbrahamPJ/npuforge-pc-kit/resolve/947791aea7dc97d1bca5d17a04bd46e89ca6e052/npuforge-pc-kit-2.zip
verify() { printf '%s  %s\n' "$1" "$2" | sha256sum -c -; }
fetch() {
  if [[ ! -f "$2" ]]; then
    curl --proto '=https' --proto-redir '=https' -fL --retry 4 -C - "$1" -o "$2.part"
    verify "$3" "$2.part"
    mv "$2.part" "$2"
  else
    verify "$3" "$2"
  fi
}
fetch "$kiturl" "$work/kit.zip" "$kitsha"
unzip -qo "$work/kit.zip" -d "$work"
kit="$work/npuforge-pc-kit-2"
"$kit/npuforge-pc" targets | grep "^$target "
if [[ -f "$ckpt" ]]; then
  verify "$sha" "$ckpt"
  header="$ckpt"
elif [[ -n "${2:-}" ]]; then
  echo 'Không thấy checkpoint đã chỉ định.' >&2; exit 1
else
  header="$work/metadata"
  curl -fsSL --retry 3 --max-filesize 1048576 -r 0-1048575 "$url" -o "$header"
fi
python3 "$root/check.py" input "$kit" "$header"
if [[ "${3:-}" = --check ]]; then exit 0; fi
free=$(df -PB1 "$work" | awk 'NR==2{print $4}')
if ((free < 26000000000)); then echo 'Cần ít nhất 26 GB trống để chuyển đổi.' >&2; exit 1; fi
if [[ ! -f "$ckpt" ]]; then fetch "$url" "$ckpt" "$sha"; fi
export TMPDIR="$work"
"$kit/npuforge-pc" convert "$ckpt" --kind plain --target "$target" --prediction auto --name WAI15_QNN --work "$work" --cache "$work/cache" --out "$root/exports"
out="$root/exports/WAI15_QNN_${target}.zip"
python3 "$root/check.py" output "$kit" "$out" "$target" "$soc"
(cd "$root/exports"; sha256sum "$(basename "$out")" > "$(basename "$out").sha256")
