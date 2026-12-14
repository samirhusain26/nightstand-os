#!/usr/bin/env python3
"""Prepares the sleep and wake recordings from the downloaded originals.

  python3 -I docs/qa/sound-samples/prepare.py <folder holding the originals> [sound ... | index]

For every candidate it measures per-second levels, picks the calmest stretch by rule, cuts it,
makes it loop without a seam, sets it to one loudness, and saves a 20-second sample here. The
candidate marked built_in also becomes android/src/main/res/raw/<sound>.ogg. It then writes
index.md from the numbers. To build a different candidate in, move built_in=True and run again.

The originals stay outside the repo; each candidate lists where its file came from. Needs ffmpeg
and ffprobe (Homebrew). Standard library only.
"""
import json, os, re, shutil, subprocess, sys

FFMPEG = shutil.which("ffmpeg") or "/opt/homebrew/bin/ffmpeg"
FFPROBE = shutil.which("ffprobe") or "/opt/homebrew/bin/ffprobe"
HERE = os.path.dirname(os.path.abspath(__file__))
RAW = os.path.normpath(os.path.join(HERE, "../../../android/src/main/res/raw"))
RATE = 32000          # Hz, mono
LOUDNESS = -24.0      # LUFS, the same for every sound
LIMIT_DB = -3.0       # dBFS: the limiter only touches peaks above this; lowered if the encoded file overshoots
PEAK = -2.0           # dBTP: the most the decoded file may reach
SAMPLE = 20           # seconds
# Left channel only: mixing two microphones into one can hollow out the sound (seen in one candidate).
PRE = "aresample=%d,pan=mono|c0=c0,highpass=f=60" % RATE
BANDS = {"full": "", "high": ",highpass=f=2000", "low": ",lowpass=f=200"}

NPS_ROMO = ('NPS Rocky Mountain sound library: "The recordings found here are in the public domain and may be '
            'downloaded and used without limitation; however, please credit the \'National Park Service\' where appropriate."')
NPS_GALLERY = ('NPS Sound Gallery: "The files are in the public domain and may be downloaded. Enjoy, and please give '
               'the appropriate credit."')
NPS_YELL = ('NPS Yellowstone sound library: "The files available here were recorded in the park and are in the public '
            'domain. They may be downloaded and used without limitation; however, please credit the \'National Park '
            'Service\' where appropriate."')
ROMO = "https://www.nps.gov/romo/learn/photosmultimedia/sounds-ambient-soundscapes.htm"
ROMO_MP3 = "https://www.nps.gov/nps-audiovideo/legacy/mp3/imr/avElement/"
OGA = "https://opengameart.org/content/"
COMMONS = "https://commons.wikimedia.org/wiki/File:"


def c(slug, src, title, by, licence, page, rule="steady", length=180, x=6, built_in=False, **more):
    return dict(slug=slug, src=src, title=title, by=by, licence=licence, page=page, rule=rule, length=length, x=x,
                built_in=built_in, **more)


# sound -> (label, candidates). SEEN, below, is what the spectrogram of each prepared stretch shows.
SOUNDS = {
    "thunderstorm": ("Thunderstorm", [
        c("black-canyon", "nps-romo/romo-ThunderstormAmbientROMO52616BlackCanyonTrail1.mp3",
          "Thunderstorm Soundscape from the Black Canyon Trail", "J. Job, National Park Service", NPS_ROMO, ROMO,
          rule="storm", length=270, built_in=True),
        c("rain-with-rumbles", "oga/amb_rain2.ogg", "AMB Rain Loop 2", "Kresiek The Furry (XeonFolf)",
          'OpenGameArt: CC0. "If you wish to credit me, just add my current username \'XeonFolf\' to your credits."',
          OGA + "amb-rain-loop-2", rule="storm", roll=4, sudden=7, length=270, window=(0, 440),
          why="the part of the recording that has rumbles"),
        c("summer-storm", "commons/Thunderstorm_after_hot_summer_day_17_minutes_01_of_04.ogg",
          "Thunderstorm after hot summer day 17 minutes 01 of 04", "stephan (via PDSounds)",
          "Wikimedia Commons: Public domain (released by its author)",
          COMMONS + "Thunderstorm_after_hot_summer_day_17_minutes_01_of_04.ogg", start=20, length=118),
    ]),
    "rain": ("Rain", [
        c("steady-rain", "oga/amb_rain2.ogg", "AMB Rain Loop 2", "Kresiek The Furry (XeonFolf)",
          'OpenGameArt: CC0. "If you wish to credit me, just add my current username \'XeonFolf\' to your credits."',
          OGA + "amb-rain-loop-2"),
        c("summer-rain", "commons/Thunderstorm_after_hot_summer_day_17_minutes_01_of_04.ogg",
          "Thunderstorm after hot summer day 17 minutes 01 of 04", "stephan (via PDSounds)",
          "Wikimedia Commons: Public domain (released by its author)",
          COMMONS + "Thunderstorm_after_hot_summer_day_17_minutes_01_of_04.ogg", length=84, window=(40, 152),
          why="between the first rolls and the loud clap", built_in=True),  # owner, session B
        c("loopable-rain", "oga-rain-ylmir/3.ogg", "Rain (loopable), file 3", "Ylmir", "OpenGameArt: CC0",
          OGA + "rain-loopable", length=40, x=4, window=(0, 45), why="the whole file"),
    ]),
    "stream": ("Stream", [
        c("black-canyon", "nps-romo/romo-StreamAmbientROMO52516BlackCanyonTrailFinal1.mp3",
          "Stream Soundscape from the Black Canyon Trail", "J. Job, National Park Service", NPS_ROMO, ROMO),
        c("forest-lawn-creek", "commons/Forest_lawn_creek.ogg", "Forest lawn creek", "Dsw4",
          "Wikimedia Commons: Public domain", COMMONS + "Forest_lawn_creek.ogg"),
        c("snowmelt", "commons/Snowmelt_Okanagan.flac", "Snowmelt flowing into lake at Okanagan Mountain Provincial Park",
          "Extemporalist", "Wikimedia Commons: CC0 (Creative Commons Zero, Public Domain Dedication)",
          COMMONS + "Snowmelt_flowing_into_lake_at_Okanagan_Mountain_Provincial_Park.flac", built_in=True),  # owner, session B
    ]),
    "night_forest": ("Night forest", [
        c("crickets", "nps-gallery/nri-Cricket.mp3", "Crickets (Mojave National Preserve)", "National Park Service",
          NPS_GALLERY, "https://www.nps.gov/subjects/sound/sounds-crickets.htm", length=17, x=3, window=(5, 26),
          why="between the recording's own fade-in and fade-out", built_in=True),
        c("chorus-frogs", "nps-romo/romo-MoraineParkWesternchorusfrogsROMO51916Final.mp3",
          "Western Chorus Frogs in Moraine Park", "J. Job, National Park Service", NPS_ROMO,
          "https://www.nps.gov/romo/learn/photosmultimedia/sounds-wildlife-soundscapes.htm"),
        c("tawny-owl", "commons/Tawny_owl_night.ogg", "Tawny owl calling at night in Tuntorp, Brastad, Sweden", "W.carter",
          "Wikimedia Commons: CC BY 4.0 (credit needed)",
          COMMONS + "Tawny_owl_calling_at_night_in_Tuntorp,_Brastad,_Sweden.ogg", window=(0, 222),
          why="before a pause the recordist left at 3 min 44 s"),
    ]),
    "ocean_waves": ("Ocean waves", [
        c("kalundborg-fjord", "commons/Oceanwavescrushing.ogg", "Oceanwavescrushing", "Luftrum",
          "Wikimedia Commons: CC BY 3.0 (credit needed)", COMMONS + "Oceanwavescrushing.ogg", length=108, window=(2, 118),
          why="between the recording's own fades", more=["Licensed under Creative Commons Attribution 3.0: https://creativecommons.org/licenses/by/3.0/",
                               "First published at https://freesound.org/people/Luftrum/sounds/48412/",
                               "Changed from the original as described above."]),
        c("river-waves", "oga/VistulaShort.mp3", "Sea and river wave sounds (VistulaShort)", "RandomMind",
          "OpenGameArt: CC0", OGA + "sea-and-river-wave-sounds", built_in=True),  # owner, session B
        c("sandy-cove", "nps-glba/glba-SandyCoveMorning.mp3", "Morning in Sandy Cove (Glacier Bay)",
          "H. Lentfer / National Park Service",
          "NPS Glacier Bay gallery: credited \"H. Lentfer / NPS\"; the page shows no licence line of its own (the "
          "nps.gov notice says material on the site is in the public domain unless marked otherwise)",
          "https://www.nps.gov/glba/learn/nature/lower-bay-soundscape-gallery.htm"),
    ]),
    "dawn_birdsong": ("Dawn birdsong (wake sound)", [
        c("sun-valley", "nps-romo/romo-DawnAmbientROMO6916SunValleyTrailFinal1.mp3",
          "Dawn Soundscape from the Sun Valley Trail", "J. Job, National Park Service", NPS_ROMO, ROMO, rule="birds",
          length=120, window=(550, 692), why="the one long bout of song, found in the spectrogram", built_in=True),
        c("dawn-chorus", "nps-yell/yell-YELLDawnChorus.mp3", "Dawn Chorus (near Mammoth Hot Springs)",
          "J. Jerrett, National Park Service", NPS_YELL,
          "https://www.nps.gov/yell/learn/photosmultimedia/sounds-dawnchorus.htm", rule="birds", length=54,
          window=(1, 61), why="the whole file"),
        c("moraine-wetland", "nps-romo/romo-MoraineWetlandAmbientROMO51816Final1.mp3",
          "Dawn Wetland Soundscape from Moraine Park", "J. Job, National Park Service", NPS_ROMO, ROMO, rule="birds",
          window=(10, 470), why="before a frog chorus starts"),
    ]),
}


# What the spectrogram of each prepared stretch shows. Nobody has listened to any of them.
SEEN = {
    ('thunderstorm', 'black-canyon'):
        'A smooth, even hush from about 100 Hz to 5 kHz with no bird streaks. Two low rolls, strongest around 250 to 600 Hz: a short one about 1 min 40 s into the loop and a long one from about 2 min 55 s to 3 min 25 s. One brief low thump near 1 min 53 s. The hush stays within 1 dB for the whole half hour of the original, so it may be the nearby stream as much as rain.',
    ('thunderstorm', 'rain-with-rumbles'):
        'Bright, even rain with single drops visible, and nothing above about 8 kHz. Two soft swells below 600 Hz, about 30 to 45 s and 3 min 50 s to 4 min 10 s into the loop. Each also brightens the rain a little, so they may be gusts rather than thunder.',
    ('thunderstorm', 'summer-storm'):
        'Heavy rain with a strong low roar under it. Loud rolls 6 to 13 s into the loop and smaller ones later. A very short dropout in the original about 27 s in.',
    ('rain', 'steady-rain'):
        'Even, bright rain with single drops visible from end to end. No rolls and no bird streaks. Nothing above about 8 kHz.',
    ('rain', 'summer-rain'):
        'A smooth wall of heavy rain over a low roar, with one small roll about two thirds of the way through.',
    ('rain', 'loopable-rain'):
        'Bass-heavy steady rain. Only 40 s long, so it comes round often.',
    ('stream', 'black-canyon'):
        'Even from end to end. Most of its energy is below 2 kHz, with fine splashes above. No bird streaks.',
    ('stream', 'forest-lawn-creek'):
        'Not even: a thump about 25 s in, and the sound turns much brighter about 50 s in, as if the microphone moved.',
    ('stream', 'snowmelt'):
        'An even trickle. The original is very quiet, so the gain is very large; two faint low ticks early on.',
    ('night_forest', 'crickets'):
        'A steady line of chirps near 4.5 to 5 kHz, about two a second, over soft wind noise. The loop is only 17 s long because the whole recording is 29 s.',
    ('night_forest', 'chorus-frogs'):
        'A dense, rhythmic frog trill between 2.2 and 3.5 kHz, about one pulse a second, and nothing else. It was recorded at 6:30 in the morning.',
    ('night_forest', 'tawny-owl'):
        "A hiss with an owl's hoot near 1 kHz every 10 to 20 s. The hoots stand far above the hiss.",
    ('ocean_waves', 'kalundborg-fjord'):
        'Waves breaking every 3 to 6 s across the whole range, with a few larger ones about 80 to 90 s into the loop. The page mentions a very distant vessel; I could not tell it apart in the picture.',
    ('ocean_waves', 'river-waves'):
        'Broad swells of wash every 8 to 15 s, even throughout. No bird streaks. It is a river, not the sea.',
    ('ocean_waves', 'sandy-cove'):
        'Bird calls all the way through (whistles near 3 to 4.5 kHz, chirps near 8 kHz). The lapping water is faint beneath them.',
    ('dawn_birdsong', 'sun-valley'):
        'One bird singing a regular phrase of three to five notes between 2.3 and 3.5 kHz about every 5 s, the whole way through, over a quiet river.',
    ('dawn_birdsong', 'dawn-chorus'):
        'Many birds at once between 2 and 8 kHz with hardly a gap, and a woodpecker drumming. Lively rather than gentle, and under a minute long.',
    ('dawn_birdsong', 'moraine-wetland'):
        'Short single calls near 3 to 5.5 kHz every 5 to 10 s over a very quiet background. The calls stand far above it.',
}


def run(*args):
    done = subprocess.run(args, capture_output=True, text=True)
    if done.returncode:
        sys.exit("failed: %s\n%s" % (" ".join(args), done.stderr[-2000:]))
    return done


def ffmpeg(*args):
    return run(FFMPEG, "-v", "error", "-nostdin", "-y", *args)


def median(v):
    return sorted(v)[len(v) // 2]


def levels(src, work):
    """RMS level of every second of the source in three bands, after the mono and rumble steps. Cached."""
    cache = os.path.join(work, "levels-" + re.sub(r"\W+", "-", os.path.basename(src)) + ".json")
    if os.path.exists(cache):
        return json.load(open(cache))
    out = {}
    for band, extra in BANDS.items():
        text = ffmpeg("-i", src, "-vn", "-af", PRE + extra + ",asetnsamples=n=%d:p=0,astats=metadata=1:reset=1,"
                      "ametadata=print:key=lavfi.astats.Overall.RMS_level:file=-" % RATE, "-f", "null", "-").stdout
        out[band] = [-120.0 if x == "-inf" else float(x) for x in re.findall(r"RMS_level=(-inf|-?[\d.]+)", text)]
    json.dump(out, open(cache, "w"))
    return out


def events(low, threshold):
    """Seconds where the band below 200 Hz stands `threshold` dB above its middle level, grouped into rolls."""
    middle, rolls = median(low), []
    for i, v in enumerate(low):
        if v >= middle + threshold:
            if rolls and i - rolls[-1][1] <= 10:
                rolls[-1][1] = i
            else:
                rolls.append([i, i])
    return rolls


def pick(lv, need, cand):
    """The start second of the calmest stretch of `need` seconds, by the candidate's rule, and its score."""
    lo, hi = cand.get("window", (3, len(lv["full"]) - 3))  # not the first or last seconds: fades and clicks
    hi = min(hi, len(lv["full"]))
    if "start" in cand:
        return cand["start"], None
    if hi - lo < need:
        sys.exit("%s: only %d s to choose from, %d needed" % (cand["slug"], hi - lo, need))
    birdy = None
    if cand["rule"] == "birds":  # only stretches where birds sing at least as much as in the file as a whole
        means = [sum(lv["high"][s:s + need]) / need for s in range(lo, hi - need + 1)]
        birdy = median(means)
    best = None
    for s in range(lo, hi - need + 1):
        full, high, low = lv["full"][s:s + need], lv["high"][s:s + need], lv["low"][s:s + need]
        if cand["rule"] == "storm":
            rolls = events(low, cand.get("roll", 8))
            quiet = median(low) + 3  # the ends must be free even of a roll's tail
            if (len(rolls) < 2 or max(low[:15]) > quiet or max(low[-15:]) > quiet
                    or max(high) > median(high) + cand.get("sudden", 4)):
                continue
            score = max(full) - median(full)
        elif cand["rule"] == "birds":
            if sum(high) / need < birdy:
                continue
            score = max(full) - median(full) + (max(low) - min(low)) / 2
        else:
            score = max(full) - min(full)
        if best is None or score < best[0]:
            best = (score, s)
    if best is None:
        sys.exit("%s: no stretch fits the %s rule" % (cand["slug"], cand["rule"]))
    return best[1], best[0]


def loudness(path):
    """Integrated loudness (LUFS), loudness range (LU) and true peak (dBFS) of a file."""
    text = run(FFMPEG, "-nostdin", "-hide_banner", "-i", path, "-af", "ebur128=peak=true", "-f", "null", "-").stderr
    tail = text[text.rfind("Summary:"):]
    grab = lambda pattern: float(re.search(pattern, tail).group(1))
    return grab(r"I:\s+(-?[\d.]+) LUFS"), grab(r"LRA:\s+(-?[\d.]+) LU"), grab(r"Peak:\s+(-?[\d.]+) dBFS")


def tenths(path, start, seconds):
    """RMS of each tenth of a second, for the seam check."""
    text = ffmpeg("-ss", str(start), "-t", str(seconds), "-i", path, "-af",
                  "asetnsamples=n=%d:p=0,astats=metadata=1:reset=1,"
                  "ametadata=print:key=lavfi.astats.Overall.RMS_level:file=-" % (RATE // 10), "-f", "null", "-").stdout
    return [-120.0 if x == "-inf" else float(x) for x in re.findall(r"RMS_level=(-inf|-?[\d.]+)", text)]


def prepare(sound, cand, originals, work):
    src = os.path.join(originals, cand["src"])
    if not os.path.exists(src):
        sys.exit("missing %s\n  download it from %s" % (src, cand["page"]))
    L, X = cand["length"], cand["x"]
    lv = levels(src, work)
    start, score = pick(lv, L + X, cand)
    full, high, low = (lv[b][start:start + L + X] for b in ("full", "high", "low"))
    base = os.path.join(work, "%s-%s" % (sound, cand["slug"]))
    seg, raw, level, ogg = base + "-seg.wav", base + "-raw.wav", base + ".wav", base + ".ogg"

    # 1. The stretch: one channel, 32 kHz, rumble below 60 Hz dropped.
    ffmpeg("-ss", str(start), "-t", str(L + X), "-i", src, "-vn", "-af", PRE, "-c:a", "pcm_f32le", seg)
    # 2. The loop: the last X seconds fade into the first X, so the end of the file joins its start.
    ffmpeg("-i", seg, "-filter_complex",
           "[0]asplit=3[a][b][c];[a]atrim=0:%d,asetpts=PTS-STARTPTS[head];[b]atrim=%d:%d,asetpts=PTS-STARTPTS[mid];"
           "[c]atrim=%d:%d,asetpts=PTS-STARTPTS[tail];[tail][head]acrossfade=d=%d:c1=qsin:c2=qsin[x];"
           "[mid][x]concat=n=2:v=0:a=1,atrim=end_sample=%d[o]" % (X, X, L, L, L + X, X, L * RATE),
           "-map", "[o]", "-c:a", "pcm_f32le", raw)
    # 3. One fixed gain to the shared loudness. The limiter runs over the loop with a second of itself on each
    #    side, so it treats the join like any other moment; it only acts on the peaks.
    before = loudness(raw)
    gain, limit_db = LOUDNESS - before[0], LIMIT_DB
    for _ in range(8):
        ffmpeg("-i", raw, "-filter_complex",
               "[0]asplit=3[a][b][c];[a]atrim=start_sample=%d,asetpts=PTS-STARTPTS[pre];"
               "[c]atrim=end_sample=%d,asetpts=PTS-STARTPTS[post];[pre][b][post]concat=n=3:v=0:a=1,"
               "volume=%.2fdB,alimiter=limit=%.4f:level=false:attack=5:release=100:latency=true,"
               "atrim=start_sample=%d:end_sample=%d,asetpts=PTS-STARTPTS[o]"
               % ((L - 1) * RATE, RATE, gain, 10 ** (limit_db / 20), RATE, (L + 1) * RATE),
               "-map", "[o]", "-c:a", "pcm_s16le", level)
        # 4. Encode, then measure what the decoder gives back: that is what plays.
        ffmpeg("-i", level, "-map_metadata", "-1", "-fflags", "+bitexact", "-c:a", "libvorbis", "-q:a", "2", ogg)
        final = loudness(ogg)
        if final[2] > PEAK:
            limit_db -= final[2] - PEAK + 0.2
        elif abs(final[0] - LOUDNESS) > 0.15:
            gain += LOUDNESS - final[0]
        else:
            break
    else:
        sys.exit("%s: could not reach %.0f LUFS under %.0f dBTP" % (ogg, LOUDNESS, PEAK))
    frames = int(run(FFPROBE, "-v", "error", "-select_streams", "a:0", "-show_entries", "stream=duration_ts",
                     "-of", "default=nw=1:nk=1", ogg).stdout.strip())
    if frames != L * RATE:
        sys.exit("%s decodes to %d samples, not %d" % (ogg, frames, L * RATE))
    # The seam: tenths of a second for 3 s either side of the join, against the same span in mid-file.
    join = tenths(ogg, L - 3, 3) + tenths(ogg, 0, 3)
    middle = tenths(ogg, L // 2 - 3, 6)
    # 5. The sample: the 20 s around the loudest second of the loop, so the least calm moment is in it.
    per_second = tenths(level, 0, L)
    seconds = [sum(per_second[i:i + 10]) / 10 for i in range(0, len(per_second) - 9, 10)]
    loudest = max(range(len(seconds)), key=lambda i: seconds[i])
    clip_len = min(SAMPLE, L)
    clip_at = max(0, min(L - clip_len, loudest - clip_len // 2))
    clip = "%s-%s.m4a" % (sound, cand["slug"])
    ffmpeg("-ss", str(clip_at), "-t", str(clip_len), "-i", level, "-af",
           "afade=t=in:d=0.25,afade=t=out:st=%.2f:d=0.25" % (clip_len - 0.25), "-c:a", "aac", "-b:a", "96k",
           os.path.join(HERE, clip))
    if cand["built_in"]:
        shutil.copyfile(ogg, os.path.join(RAW, sound + ".ogg"))
    return dict(cand, sound=sound, start=start, end=start + L + X, score=score, clip=clip, clip_at=clip_at,
                source_level=median(full), loudest=max(full) - median(full), quietest=median(full) - min(full),
                high_peak=max(high) - median(high), low_peak=max(low) - median(low),
                bright=median(high) - median(full), gain=gain, loop_lufs=final[0], loop_lra=final[1],
                loop_peak=final[2], limited=before[2] + gain > limit_db, limit_db=limit_db,
                seam=max(join) - min(join), mid=max(middle) - min(middle), bytes=os.path.getsize(ogg))


HEAD = """
# Sound samples to listen to

**Nobody has listened to any of these.** They were chosen by measuring loudness second by second and by looking at
spectrograms (pictures of pitch over time). Both can miss a bird, a voice, a car or a loop that sounds odd, so a person
needs to hear them before they count as final.

- **What is here:** three 20-second clips for each recorded sound. Each clip is the least calm 20 seconds of that
  candidate's loop, so its worst moment is in the clip. In Finder, select a file and press Space.
- **Built in** marks the one the app plays today. To change it, name the clip you prefer: `prepare.py` in this folder
  rebuilds the loop (move `built_in=True` to that candidate and run it again).
- **Fan** is the board's own hiss, not a recording, so it has no clips. It measures -23.0 LUFS, 1 dB above the recordings.
- **The originals** are not in the repo. They were downloaded, with no account anywhere, to
  `~/.cache/subwayguide-sound-originals/` on the MacBook; every candidate below links the page it came from.

## How each file was made

The recipe in [sleep-sounds.md](../../research/sleep-sounds.md), section E, with three changes that the measurements
asked for:

1. **The stretch** is picked by rule from per-second levels in three bands (everything, above 2 kHz, below 200 Hz), not
   by eye. The rule is named for each candidate.
2. **One microphone, not two mixed.** The left channel alone. Mixing the two channels hollowed out one candidate.
3. **One fixed gain per file** to -24 LUFS, instead of ffmpeg's automatic levelling, which would turn the bed down
   under every roll of thunder. A limiter holds peaks at -2 dBTP or less and touches nothing else. Loudness and peak are
   measured on the encoded file, which is what plays.

Otherwise as written there: 32 kHz mono, rumble below 60 Hz removed, the last 6 seconds faded into the first 6 so the end
of the file joins its start (3 or 4 seconds for the two short ones), Ogg Vorbis at quality 2. Each file decodes to a
whole number of seconds, checked to the sample.

"Level change across the join" is the gap between the loudest and quietest tenth of a second within 3 seconds either
side of the join. It should be no larger than the same figure taken in the middle of the file.
"""

RULES = {
    "steady": "the stretch with the smallest gap between its loudest and quietest second",
    "storm": "at least two soft rolls, the first and last 15 s free of them, nothing sudden above 2 kHz, "
             "then the stretch whose loudest second stands least above its middle level",
    "birds": "among the stretches with at least the file's usual amount of birdsong, the one with the smallest "
             "loudest second and the least change below 200 Hz (no engines, no wind)",
}


def short(licence):
    if "public domain" in licence.lower() and "CC0" not in licence:
        return "Public domain"
    return re.split(r' \(|\. "', licence.split(": ", 1)[1])[0]


def credits(built):
    """res/raw/sounds_credits.txt: who made each bundled recording, and under what terms."""
    out = ["Sounds in Subway Board", "",
           "Each file is a short stretch of the recording named below: one channel, 32 kHz, rumble below 60 Hz removed,",
           "set to a shared loudness, its end faded into its start so it loops, and encoded as Ogg Vorbis",
           "(docs/qa/sound-samples/prepare.py). The Fan sound and the alarm tones are generated by the app.", ""]
    for r in built:
        out += ["%s.ogg" % r["sound"], '  "%s" by %s.' % (r["title"], r["by"]), "  %s" % r["licence"], "  %s" % r["page"]]
        out += ["  %s" % line for line in r.get("more", [])] + [""]
    open(os.path.join(RAW, "sounds_credits.txt"), "w").write("\n".join(out))


def index(results):
    # Measurements come from the last run; names, licences and notes from the table above.
    table = {(sound, cand["slug"]): cand for sound, (_, cands) in SOUNDS.items() for cand in cands}
    results = [dict(r, **table[(r["sound"], r["slug"])]) for r in results if (r["sound"], r["slug"]) in table]
    built = [r for sound in SOUNDS for r in results if r["sound"] == sound and r["built_in"]]
    out = [HEAD.strip(), "", "## Built in today", "",
           "| Sound | Clip | From | Licence | Loop | Size |", "|---|---|---|---|---|---|"]
    for r in built:
        out.append("| %s | [%s](%s) | %s | %s | %d s | %.2f MB |" % (
            SOUNDS[r["sound"]][0], r["clip"], r["clip"], r["by"], short(r["licence"]), r["length"], r["bytes"] / 1e6))
    out += ["", "Fan is generated by the app. Together the six files are %.1f MB." % (sum(r["bytes"] for r in built) / 1e6), ""]
    credits(built)
    for sound, (label, _) in SOUNDS.items():
        rows = [r for r in results if r["sound"] == sound]
        if not rows:
            continue
        out += ["## " + label, ""]
        for r in rows:
            built = " **(built in)**" if r["built_in"] else ""
            how = "set by hand from the level table" if r["score"] is None else RULES[r["rule"]]
            if "window" in r:
                how += "; searched only %d s to %d s, %s" % (r["window"][0], r["window"][1], r["why"])
            out += [
                "### [%s](%s)%s" % (r["clip"], r["clip"], built), "",
                "- **Source:** \"%s\" by %s. [Page](%s)." % (r["title"], r["by"], r["page"]),
                "- **Licence as shown:** %s" % r["licence"],
                "- **Stretch used:** %d s to %d s of the original (%s). The loop is %d s; the clip starts %d s into it."
                % (r["start"], r["end"], how, r["length"], r["clip_at"]),
                "- **Measured on the original stretch:** middle level %.1f dBFS; loudest second +%.1f dB, quietest "
                "-%.1f dB; above 2 kHz the loudest second is +%.1f dB, below 200 Hz +%.1f dB; the part above 2 kHz "
                "sits %.1f dB under the whole." % (r["source_level"], r["loudest"], r["quietest"], r["high_peak"],
                                                 r["low_peak"], -r["bright"]),
                "- **Measured on the prepared loop:** %.1f LUFS, range %.1f LU, peak %.1f dBFS, gain %+.1f dB%s; "
                "level change across the join %.1f dB (the same span in mid-file: %.1f dB); %.2f MB."
                % (r["loop_lufs"], r["loop_lra"], r["loop_peak"], r["gain"],
                   ", limiter touched the peaks" if r["limited"] else ", limiter idle", r["seam"], r["mid"],
                   r["bytes"] / 1e6),
                "- **Seen in the spectrogram (not heard):** %s" % SEEN.get((r["sound"], r["slug"]), "not looked at"), "",
            ]
    open(os.path.join(HERE, "index.md"), "w").write("\n".join(out))


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    originals = os.path.expanduser(sys.argv[1])
    work = os.path.join(originals, "work")
    os.makedirs(work, exist_ok=True)
    results_file = os.path.join(work, "results.json")
    results = json.load(open(results_file)) if os.path.exists(results_file) else []
    wanted = [] if sys.argv[2:] == ["index"] else sys.argv[2:] or list(SOUNDS)  # "index": only rewrite index.md
    for sound in wanted:
        results = [r for r in results if r["sound"] != sound]
        for cand in SOUNDS[sound][1]:
            r = prepare(sound, cand, originals, work)
            results.append(r)
            print("%-13s %-18s %4d-%-4d s  loudest +%4.1f dB  high +%4.1f  low +%4.1f  gain %+5.1f  %5.1f LUFS  "
                  "peak %5.1f  seam %.1f/%.1f dB  %.2f MB%s" % (
                      sound, r["slug"], r["start"], r["end"], r["loudest"], r["high_peak"], r["low_peak"], r["gain"],
                      r["loop_lufs"], r["loop_peak"], r["seam"], r["mid"], r["bytes"] / 1e6,
                      "  BUILT IN" if r["built_in"] else ""))
    json.dump(results, open(results_file, "w"))
    index(results)


if __name__ == "__main__":
    main()
