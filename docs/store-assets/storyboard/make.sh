#!/bin/zsh
# Paints the landscape, sets the phones and words on it, and cuts it into eight Google Play pictures. Needs Chrome, ImageMagick and pilgrim-ios beside this repository, which holds the Emaki brush and the fonts.
set -e
cd ${0:a:h}; mkdir -p out
IOS=${PILGRIM_IOS:-../../../../pilgrim-ios}; IOS=${IOS:a}
[[ -d $IOS/docs/superpowers/reference/emaki ]] || { echo "No Emaki brush in $IOS. Set PILGRIM_IOS." >&2; exit 1 }
ln -sfn $IOS/docs/superpowers/reference/emaki out/emaki; ln -sfn "$IOS/Pilgrim/Support Files/Fonts" out/fonts
# Emaki's own brush, on a sheet eight pages wide. The edge shading goes, because it would show at every join.
sed 's/const W = 1000,/const W = 8000,/; s/H = 1500;/H = 2173;/; s/i < 520/i < 6000/; s/vg = 1 - 0.055 \* Math.pow(.*, 3);/vg = 1;/' out/emaki/engine.js > out/engine.js
shoot() { "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --hide-scrollbars --user-data-dir=$PWD/out/profile --allow-file-access-from-files --window-size=$2 --virtual-time-budget=120000 --screenshot=$PWD/out/$3.png "file://$PWD/$1.html" 2>/dev/null }
[[ $1 == board ]] || shoot paint 8000,2173 scroll
shoot board 11520,2560 board
names=(quiet-walk path-appears say-it sit-still where-youve-been seal painting stays-with-you)
for i in {1..8}; do magick out/board.png -crop 1440x2560+$((1440 * (i - 1)))+0 +repage -alpha off -quality 92 $i-$names[i].jpg; done
