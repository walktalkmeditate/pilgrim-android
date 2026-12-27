"""Writes the made-up demo walks of pilgrim-ios (ScreenshotDataSeeder.swift) as a .pilgrim file that Android can import.

Usage: make_walks.py path/to/ScreenshotDataSeeder.swift demo.pilgrim [--archived]
"""
import json, math, random, re, sys, uuid, zipfile
from datetime import datetime, timedelta
src, out = sys.argv[1], sys.argv[2]
swift = open(src).read()
intentions = re.findall(r'"([^"]+)"', swift.split("intentions = [")[1].split("]")[0])
talk = [
    "The morning light through the trees was extraordinary. I stopped where the river bends and just watched it move past for a while, unhurried, the way a river carries only what it must and lets the rest go.",
    "I keep coming back to this idea that walking is thinking. The rhythm of it loosens something in my mind, the same slow loosening I feel beside a river, the kind of stillness a river only offers once you stop asking it for anything.",
    "Heard a bird I couldn't identify. Something between a whistle and a question. Made me smile.",
    None,
    "There's a bend in the trail where you can see the whole valley. Stood there until my breathing matched the clouds.",
]
TODAY = datetime.now().astimezone().replace(hour=0, minute=0, second=0, microsecond=0)
random.seed(7)
def smooth(p, n=22):
    r = []
    for i in range(len(p) - 1):
        a, b, c, d = p[max(i-1, 0)], p[i], p[i+1], p[min(i+2, len(p)-1)]
        for k in range(n):
            t = k / n
            r.append([0.5*((2*b[j]) + (-a[j]+c[j])*t + (2*a[j]-5*b[j]+4*c[j]-d[j])*t*t + (-a[j]+3*b[j]-3*c[j]+d[j])*t**3) for j in range(3)])
    r.append(list(p[-1]))
    ph = random.random() * 6
    return [[q[0] + 0.00022*math.sin(i/7+ph) + 0.0001*math.sin(i/2.7), q[1] + 0.0003*math.cos(i/9+ph) + 0.00012*math.sin(i/3.1), q[2]] for i, q in enumerate(r)]
walks = []
blocks = swift.split("static let walks")[1].split("static var stressWalks")[0].split("ScreenshotWalk(")[1:]
def num(b, k, d=None):
    m = re.search(k + r": (-?[\d.]+)", b); return float(m[1]) if m else d
def add(b, ago, n, hour=None):
    start = TODAY - timedelta(days=ago) + timedelta(hours=hour or num(b, "hour"), minutes=(n * 13) % 46)
    T, M = num(b, "talkMinutes"), num(b, "meditateMinutes")
    pts = smooth([tuple(map(float, x)) for x in re.findall(r"\((-?[\d.]+), (-?[\d.]+), (\d+)\)", b.split("routePoints")[1].split("]")[0])])
    # the demo's routes are short for its times, and Android measures the route: fit the times to it
    metres = sum(math.dist((a[0] * 111195, a[1] * 111195 * math.cos(math.radians(a[0]))), (c[0] * 111195, c[1] * 111195 * math.cos(math.radians(a[0])))) for a, c in zip(pts, pts[1:]))
    mins = max(round(metres / 1000 * 12.6 + M) + n % 3, T + M + 6); t0 = start.timestamp(); at = lambda m: t0 + m * 60
    i = re.search(r"intention: (?:intentions\[(\d)\]|\"([^\"]+)\")", b); tr = re.search(r"transcription: transcriptions\[(\d)\]", b)
    fav = re.search(r'favicon: "(\w+)"', b)
    ev = [("seekMode" if "seekMode" in b else "honorMode", 0)] if "Mode.rawValue" in b else []
    ev += [(m[1], float(m[2])) for m in re.finditer(r"EventType\.((?:seek|honor)Arrival)\.rawValue, ([\d.]+)", b)]
    features = [{"type": "Feature", "geometry": {"type": "LineString", "coordinates": [[q[1], q[0], q[2]] for q in pts]},
                 "properties": {"timestamps": [at(mins * k / (len(pts) - 1)) for k in range(len(pts))]}}]
    walks.append({"schemaVersion": "1.0", "id": str(uuid.uuid5(uuid.NAMESPACE_DNS, f"pilgrim-demo-{n}")).upper(), "type": "walking", "startDate": t0 + 0.1234567, "endDate": at(mins) + 0.1234567,
        "stats": {"distance": metres, "steps": int(metres * 1.36), "activeDuration": mins * 60, "pauseDuration": 0, "ascent": num(b, "ascend"), "descent": num(b, "descend"), "talkDuration": T * 60, "meditateDuration": M * 60},
        "weather": {"temperature": num(b, "weatherTemperature"), "condition": re.search(r'weatherCondition: "(\w+)"', b)[1], "humidity": num(b, "weatherHumidity"), "windSpeed": num(b, "weatherWindSpeed")},
        "route": {"type": "FeatureCollection", "features": features}, "pauses": [],
        "activities": [{"type": "meditation", "startDate": at(mins * .55), "endDate": at(mins * .55 + M)}] if M else [],
        "voiceRecordings": [{"startDate": at(mins * .25), "endDate": at(mins * .25 + T), "duration": T * 60, "transcription": talk[int(tr[1])] if tr else "The bells had just stopped when we came into the square.", "wordsPerMinute": 118, "isEnhanced": False}] if T else [],
        "intention": (intentions[int(i[1])] if i[1] else i[2]) if i else None, "heartRates": [], "workoutEvents": [{"timestamp": at(m * mins / num(b, "durationMinutes")), "type": t} for t, m in ev],
        "favicon": fav[1] if fav else None, "isRace": False, "isUserModified": False, "finishedRecording": True})
for n, b in enumerate(blocks): add(b, int(num(b, "daysAgo")), n)
# the moon before this one, so that a painting is whole
for n, (k, ago, hour) in enumerate([(1, 23, 7), (3, 26, 16), (0, 30, 6), (2, 34, 17), (4, 39, 8), (3, 47, 9), (0, 55, 7)]): add(blocks[k], ago, 10 + n, hour)
for w in walks:
    for k in [k for k, v in w.items() if v is None]: del w[k]
manifest = {"schemaVersion": "1.0", "exportDate": TODAY.timestamp(), "appVersion": "2.2.0", "walkCount": len(walks), "customPromptStyles": [], "intentions": [], "events": [],
    "preferences": {"distanceUnit": "mi", "altitudeUnit": "ft", "speedUnit": "mph", "energyUnit": "kcal", "celestialAwareness": False, "zodiacSystem": "tropical", "beginWithIntention": False}}
if "--archived" in sys.argv:
    manifest["archived"] = [{"id": str(uuid.uuid5(uuid.NAMESPACE_DNS, f"pilgrim-demo-old-{i}")).upper(), "startDate": (TODAY - timedelta(days=70 + i * 6, hours=-9)).timestamp(), "endDate": (TODAY - timedelta(days=70 + i * 6, hours=-10.5)).timestamp(),
        "archivedAt": TODAY.timestamp(), "stats": {"distance": 3000 + 400 * i, "activeDuration": 4500, "talkDuration": 300, "meditateDuration": 600, "steps": 5000 + i}} for i in range(12)]
with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("manifest.json", json.dumps(manifest))
    for w in walks: z.writestr(f"walks/{w['id']}.json", json.dumps(w))
for w in walks: print(datetime.fromtimestamp(w["startDate"], TODAY.tzinfo).strftime("%b %d %H:%M"), round(w["stats"]["distance"] / 1609, 2), "mi", round((w["endDate"] - w["startDate"]) / 60), "min", w["stats"]["talkDuration"] / 60, w["stats"]["meditateDuration"] / 60, w.get("favicon"), w["weather"]["condition"], [e["type"] for e in w["workoutEvents"]])
print(len(walks), "walks,", len(manifest.get("archived", [])), "archived")
