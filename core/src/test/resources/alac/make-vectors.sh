#!/bin/bash
# Rebuilds the ALAC test vectors: signals synthesised by ffmpeg, encoded by the macOS encoder
# (afconvert) and by ffmpeg's own ALAC encoder, each kept next to the PCM it was made from.
#
#   make-vectors.sh committed <dir>   the small set committed beside this script
#   make-vectors.sh corpus <dir>      the same signals over 30 s and more encoder settings,
#                                     for AlacCorpusTest (ALAC_CORPUS=<dir>)
#
#   make-vectors.sh crafted <dir>     decodes every .caf of <dir> with afconvert into the
#                                     .wav beside it: the hand-built packets AlacCraftedPacketTest
#                                     writes, and what the macOS decoder makes of them
#
# afconvert accepts 352 or 4096 frames per packet for ALAC and nothing else (measured on
# macOS 26: every other count fails with "fmt?").
#
# A vector is <signal>.wav plus one <signal>.<encoding>.caf per encoding of it.
set -euo pipefail

mode=${1:?committed, corpus or crafted}
out=${2:?output directory}
ffmpeg=${FFMPEG:-/opt/homebrew/bin/ffmpeg}
afconvert=/usr/bin/afconvert
mkdir -p "$out"

tone="0.25*sin(2*PI*220*t)*exp(-4*mod(t,0.3))+0.2*sin(2*PI*277.18*t+0.4)"
tone="$tone+0.15*sin(2*PI*329.63*t)*(0.6+0.4*sin(2*PI*3*t))"
tone="$tone+0.1*sin(2*PI*1760*t)*exp(-9*mod(t,0.17))"

left() {
    case $1 in
        sweep) echo "0.9*sin(2*PI*(50+6000*mod(t,1.5))*mod(t,1.5))" ;;
        noise) echo "2*random(0)-1" ;;
        hiss) echo "0.03*(2*random(0)-1)" ;;
        silence) echo "0" ;;
        music) echo "$tone+0.01*(2*random(0)-1)" ;;
        square) echo "if(lt(mod(t*441,1),0.5),1,-1)" ;;
        clicks) echo "if(lt(mod(t*200,1),0.004),0.8,0)" ;;
        nyquist) echo "if(mod(n,2),1,-1)" ;;
        loud) echo "clip(4*($tone)+0.3*(2*random(0)-1),-1,1)" ;;
        quiet) echo "0.0001*sin(2*PI*440*t)" ;;
        bursts) echo "if(lt(mod(t,0.05),0.01),2*random(0)-1,0)" ;;
    esac
}

# random(1) starts from the same state as random(0): drawing twice per sample is what makes
# the right channel a different sequence, without which noise is one channel sent twice.
right() {
    case $1 in
        sweep) echo "0.7*sin(2*PI*(9000-5000*mod(t,1.5))*mod(t,1.5))" ;;
        noise) echo "0*random(1)+2*random(1)-1" ;;
        hiss) echo "0.03*(0*random(1)+2*random(1)-1)" ;;
        silence) echo "0" ;;
        music) echo "0.8*($tone)+0.05*sin(2*PI*523.25*t)+0.01*(2*random(1)-1)" ;;
        square) echo "if(lt(mod(t*1000,1),0.3),-1,1)" ;;
        clicks) echo "if(lt(mod(t*130,1),0.006),-0.6,0)" ;;
        nyquist) echo "if(mod(n,3),-1,1)" ;;
        loud) echo "clip(3*($tone)+0.3*(0*random(1)+2*random(1)-1),-1,1)" ;;
        quiet) echo "0.0002*sin(2*PI*311*t)" ;;
        bursts) echo "if(lt(mod(t,0.07),0.02),0*random(1)+2*random(1)-1,0)" ;;
    esac
}

# signal <name> <kind> <channels> <rate> <seconds>
signal() {
    local exprs
    exprs=$(left "$2")
    if [ "$3" = 2 ]; then exprs="$exprs|$(right "$2")"; fi
    "$ffmpeg" -hide_banner -loglevel error -y -f lavfi \
        -i "aevalsrc=exprs='$exprs':s=$4:d=$5" -c:a pcm_s16le -bitexact "$out/$1.wav"
}

# encode <name> <encoding>...
encode() {
    local name=$1 encoding
    shift
    for encoding in "$@"; do
        local caf="$out/$name.$encoding.caf"
        case $encoding in
            af*)
                "$afconvert" --no-filler -f caff -d "alac#${encoding#af}" "$out/$name.wav" "$caf"
                ;;
            ff)
                "$ffmpeg" -hide_banner -loglevel error -y -i "$out/$name.wav" -c:a alac \
                    -bitexact -f caf "$caf"
                ;;
            ffverbatim)
                "$ffmpeg" -hide_banner -loglevel error -y -i "$out/$name.wav" -c:a alac \
                    -compression_level 0 -bitexact -f caf "$caf"
                ;;
            fforder30)
                "$ffmpeg" -hide_banner -loglevel error -y -i "$out/$name.wav" -c:a alac \
                    -min_prediction_order 1 -max_prediction_order 30 -bitexact -f caf "$caf"
                ;;
        esac
    done
}

if [ "$mode" = crafted ]; then
    for caf in "$out"/*.caf; do
        "$afconvert" --no-filler -f WAVE -d LEI16 "$caf" "${caf%.caf}.wav"
    done
elif [ "$mode" = committed ]; then
    signal sweep_stereo_44100 sweep 2 44100 0.08
    encode sweep_stereo_44100 af352 af4096 ff
    signal noise_stereo_44100 noise 2 44100 0.03
    encode noise_stereo_44100 af352 ff
    signal noise_mono_48000 noise 1 48000 0.1
    encode noise_mono_48000 af4096 ff
    signal hiss_stereo_44100 hiss 2 44100 0.03
    encode hiss_stereo_44100 af352
    signal silence_stereo_44100 silence 2 44100 0.03
    encode silence_stereo_44100 af352
    signal silence_mono_48000 silence 1 48000 0.02
    encode silence_mono_48000 af352 ff
    signal music_stereo_44100 music 2 44100 0.12
    encode music_stereo_44100 af352 af4096 ff
    signal music_mono_44100 music 1 44100 0.1
    encode music_mono_44100 af352 ff
    signal music_stereo_48000 music 2 48000 0.05
    encode music_stereo_48000 af352
    signal square_stereo_44100 square 2 44100 0.03
    encode square_stereo_44100 af352 ff
    signal square_mono_48000 square 1 48000 0.02
    encode square_mono_48000 af352
    signal clicks_stereo_44100 clicks 2 44100 0.03
    encode clicks_stereo_44100 af352
    signal bursts_stereo_44100 bursts 2 44100 0.04
    encode bursts_stereo_44100 af352
    signal nyquist_mono_48000 nyquist 1 48000 0.02
    encode nyquist_mono_48000 af352
    signal quiet_stereo_44100 quiet 2 44100 0.03
    encode quiet_stereo_44100 af352
else
    for kind in sweep noise hiss silence music square clicks nyquist loud quiet bursts; do
        for rate in 44100 48000; do
            signal "${kind}_stereo_$rate" "$kind" 2 "$rate" 30.013
            encode "${kind}_stereo_$rate" af352 af4096 ff ffverbatim fforder30
            signal "${kind}_mono_$rate" "$kind" 1 "$rate" 30.013
            encode "${kind}_mono_$rate" af352 af4096 ff ffverbatim fforder30
        done
    done
fi
