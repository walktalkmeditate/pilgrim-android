// SPDX-License-Identifier: GPL-3.0-or-later
// Appended for one run to UnitTests/Emaki/EmakiWordsTests.swift in pilgrim-ios at 6b112a5,
// with OUT replaced by a folder. Every number was then rounded to six decimals.

/// Writes `years.json` for the Android tests: made-up walks and what iOS decides for every moon.
final class EmakiYearsForAndroid: XCTestCase {
    struct Shape: Codable {
        var isCircle: Bool, size: Double, east = 0.0, turn = 0.0, isThereAndBack = false, hill = 0.0
        var pauseAt: Int?

        func line(_ latitude: Double, _ longitude: Double) -> EmakiLine? {
            let steps = isCircle ? EmakiWalks.circle(radius: size, east: east, from: turn) : EmakiWalks.straight(size, heading: turn * 360, back: isThereAndBack)
            var fixes = EmakiWalks.fixes(steps, latitude: latitude, longitude: longitude)
            for index in fixes.indices {
                fixes[index].altitude = hill * sin(Double(index) / Double(fixes.count - 1) * .pi)
                if let pauseAt, index > pauseAt { fixes[index].time += 600 }
            }
            return EmakiLine(fixes)
        }
    }

    struct Recipe: Codable {
        var id: String, start: Int, minutes = 60, km = 3.0, climb = 0.0, sit = 0.0, talk = 0.0
        var isReleased = false
        var latitude, longitude: Double?
        var condition: String?
        var temperature, humidity, wind: Double?
        var mark: EmakiMark?
        var seekArrivals = 0, waypoints = 0
        var isHonor = false, honorArrival = false
        var photos: [String] = []
        var shape: Shape?

        var walk: EmakiWalk {
            let start = Date(timeIntervalSince1970: Double(start))
            var walk = EmakiWalk(id: UUID(uuidString: id)!, start: start, end: start.addingTimeInterval(Double(minutes) * 60), km: km)
            (walk.sitMinutes, walk.talkMinutes, walk.isReleased) = (sit, talk, isReleased)
            if isReleased { return walk }
            (walk.climb, walk.latitude, walk.longitude, walk.condition) = (climb, latitude, longitude, condition.flatMap(WeatherCondition.init))
            (walk.temperature, walk.humidity, walk.windSpeed, walk.mark) = (temperature, humidity, wind, mark)
            (walk.seekArrivals, walk.waypoints, walk.isHonor, walk.honorArrival, walk.photos) = (seekArrivals, waypoints, isHonor, honorArrival, photos)
            walk.line = shape.flatMap { $0.line(latitude ?? 40, longitude ?? 0) }
            return walk
        }
    }

    struct Moon: Codable { var decided: EmakiLedger.Entry, painted: EmakiComposition, words: String }
    struct Case: Codable { var name: String, zodiac: String?, isSouthern: Bool, now: Int, walks: [Recipe], archivedLater: [String], moons, moonsAfter: [Moon] }

    private func moons(_ book: EmakiBook) -> [Moon] {
        book.leaves.map { leaf in
            var painted = book.composition(of: leaf) { $0.hasPrefix("gone") ? nil : [[214, 78, 62], [40, 90, 120]] }
            var words = EmakiWords.description(of: painted)
            let count = painted.month.walks.count + painted.month.released.count
            if count > 1 {
                let spelled = NumberFormatter.localizedString(from: count as NSNumber, number: .spellOut)
                words = words.replacingOccurrences(of: spelled.prefix(1).uppercased() + spelled.dropFirst() + " walks", with: "\(count) walks")
            }
            for index in painted.month.walks.indices {
                let walk = painted.month.walks[index]
                painted.month.walks[index].route = stride(from: 0, to: walk.route.count, by: 20).map { walk.route[$0] }
                painted.month.walks[index].dwell = stride(from: 0, to: walk.dwell.count, by: 20).map { walk.dwell[$0] }
                painted.month.walks[index].profile = walk.profile.map { profile in stride(from: 0, to: profile.count, by: 16).map { profile[$0] } }
            }
            return Moon(decided: leaf.decided, painted: painted, words: words)
        }
    }

    private func make(_ name: String, seed: Int, home: (Double, Double), moonsOf range: Range<Int>, zodiac: ZodiacSystem?, extra: [String]) throws -> Case {
        let random = EmakiRandom(seed)
        func pick<T>(_ all: [T]) -> T { all[min(all.count - 1, Int(random() * Double(all.count)))] }
        func round(_ value: Double) -> Double { (value * 100).rounded() / 100 }
        var walks: [Recipe] = []
        func add(_ start: Date, _ theme: Int) {
            var walk = Recipe(id: String(format: "00000000-0000-0000-0000-%012d", walks.count), start: Int(start.timeIntervalSince1970))
            let isAway = random() < 0.08
            (walk.latitude, walk.longitude) = isAway ? pick([(48.0, 170.0), (-35.0, -120.0), (62.0, 20.0)]) : home
            if random() < 0.06 { (walk.latitude, walk.longitude) = (nil, nil) }
            walk.minutes = Int(20 + random() * 200)
            walk.km = round(1 + random() * 9)
            walk.climb = round(random() * (theme == 0 ? 600 : 60))
            walk.sit = random() < (theme == 4 ? 0.9 : 0.2) ? round(random() * 45) : 0
            walk.talk = random() < (theme == 10 ? 0.9 : 0.25) ? round(random() * 60) : 0
            walk.condition = random() < 0.15 ? nil : pick(["clear", "partlyCloudy", "overcast", "lightRain", "heavyRain", "thunderstorm", "snow", "fog", "wind", "haze"])
            if random() < 0.6 { walk.condition = [5: "wind", 6: "heavyRain", 7: "snow"][theme] ?? "clear" }
            walk.temperature = random() < 0.2 ? nil : round(-8 + random() * 44)
            walk.humidity = random() < 0.2 ? nil : round(random())
            walk.wind = random() < 0.2 ? nil : round(random() * 14)
            walk.mark = random() < 0.2 ? pick([.transformative, .peaceful, .extraordinary]) : nil
            walk.seekArrivals = random() < 0.08 ? 1 : 0
            walk.waypoints = random() < 0.2 ? Int(1 + random() * 4) : 0
            walk.isHonor = random() < (theme == 9 ? 0.7 : 0.04)
            walk.honorArrival = walk.isHonor && random() < 0.5
            walk.photos = (0..<(random() < (theme == 8 ? 0.9 : 0.15) ? Int(1 + random() * 4) : 0)).map { random() < 0.2 ? "gone\($0)" : "photo\($0)" }
            let isLoop = random() < (theme == 1 ? 0.95 : 0.4)
            if random() < 0.9 {
                walk.shape = Shape(
                    isCircle: isLoop, size: isLoop ? pick([300, 320, 900]) : pick([1000, 1000, 2500, 90]), east: isLoop ? pick([0, 0, 0, 5000, 9000]) : 0,
                    turn: round(random()), isThereAndBack: random() < 0.4, hill: random() < 0.5 ? round(random() * 200) : 0, pauseAt: random() < 0.3 ? 30 : nil)
            }
            walks.append(walk)
        }
        for moon in range {
            let theme = Int(random() * 13)
            if theme == 12 { continue }
            for _ in 0..<Int(2 + random() * 9) {
                let hour = random() < (theme == 3 ? 0.8 : 0.08) ? pick([0.5, 2, 22, 23.5]) : 5 + random() * 14
                add(EmakiWalks.hour(hour, day: Int(random() * 29), of: moon, longitude: home.1), theme)
            }
        }
        for text in extra { add(try XCTUnwrap(ISO8601DateFormatter().date(from: text)), 11) }

        let wishes = EmakiWishes(zodiac: zodiac, hemisphere: home.0 < 0 ? .southern : .northern), now = EmakiWalks.day(10, of: range.upperBound)
        let book = EmakiBook(walks.map(\.walk), ledger: .init(), wishes: wishes, now: now)
        let later = walks.filter { _ in random() < 0.3 }.map(\.id)
        let archived = walks.map { walk in
            var walk = walk
            walk.isReleased = later.contains(walk.id)
            return walk.walk
        }
        let after = EmakiBook(archived, ledger: book.ledger, wishes: wishes, now: now)
        return Case(
            name: name, zodiac: zodiac?.rawValue, isSouthern: home.0 < 0, now: Int(now.timeIntervalSince1970), walks: walks, archivedLater: later,
            moons: moons(book), moonsAfter: moons(after))
    }

    func testWrite() throws {
        let cases = [
            try make("north", seed: 11, home: (40, 10), moonsOf: 318..<346, zodiac: .tropical, extra: [
                "2026-03-03T09:00:00Z", "2026-08-13T02:00:00Z", "2026-12-21T12:00:00Z", "2026-05-20T12:00:00Z", "2027-06-21T18:00:00Z"]),
            try make("south", seed: 23, home: (-38, 150), moonsOf: 324..<350, zodiac: .sidereal, extra: [
                "2026-08-28T01:00:00Z", "2026-09-22T23:00:00Z", "2026-12-13T15:00:00Z", "2027-05-20T02:00:00Z"]),
            try make("plain", seed: 5, home: (52, -4), moonsOf: 330..<340, zodiac: nil, extra: []),
        ]
        for each in cases {
            print("CASE", each.name, each.walks.count, Set(each.moons.map(\.decided.scene.rawValue)).sorted(), Set(each.moons.compactMap(\.decided.visitor?.rawValue)).sorted(), Set(each.moons.compactMap(\.painted.month.rule?.rawValue)).sorted(), Set(each.moons.flatMap { $0.decided.leftOut.map(\.rawValue) }).sorted(), each.moons.filter { $0.painted.month.turningPigment != nil }.count, each.moons.filter(\.painted.month.hasReturningLake).count)
        }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        try encoder.encode(cases).write(to: URL(fileURLWithPath: "OUT/years.json"))
    }
}
