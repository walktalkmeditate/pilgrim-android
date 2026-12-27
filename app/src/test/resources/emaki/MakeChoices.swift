// SPDX-License-Identifier: GPL-3.0-or-later
// Appended for one run to UnitTests/Emaki/EmakiWordsTests.swift in pilgrim-ios at 6b112a5,
// with OUT replaced by a folder.

/// Writes `choices.txt` for the Android tests: scene, visitor and left-out accents of every moon of 200 small walkers.
final class EmakiChoicesForAndroid: XCTestCase {
    private func walks(_ seed: Int) -> [EmakiWalk] {
        let random = EmakiRandom(seed)
        var walks: [EmakiWalk] = []
        for moon in 320..<334 {
            for _ in 0..<Int(1 + random() * 7) {
                let hour = random() * 24, day = Int(random() * 29)
                let start = Date(timeIntervalSince1970: EmakiWalks.hour(hour, day: day, of: moon).timeIntervalSince1970.rounded(.down))
                var walk = EmakiWalk(id: UUID(uuidString: String(format: "00000000-0000-0000-0000-%012d", walks.count))!, start: start, end: start.addingTimeInterval(3600))
                walk.km = 1 + random() * 9
                walk.climb = random() * 120
                walk.sitMinutes = random() < 0.3 ? random() * 45 : 0
                walk.talkMinutes = random() < 0.3 ? random() * 45 : 0
                walk.condition = WeatherCondition(rawValue: ["clear", "partlyCloudy", "overcast", "lightRain", "heavyRain", "thunderstorm", "snow", "fog", "wind", "haze"][Int(random() * 10)])
                walk.windSpeed = random() * 14
                walk.temperature = -8 + random() * 44
                walk.isHonor = random() < 0.1
                walk.photos = Array(repeating: "photo", count: random() < 0.3 ? Int(1 + random() * 4) : 0)
                let shape = random()
                walk.line = shape < 0.4 ? EmakiWalks.loop : shape < 0.8 ? EmakiWalks.line : nil
                (walk.latitude, walk.longitude) = (random() < 0.1 ? 48 : 40, 0)
                walk.mark = random() < 0.2 ? .extraordinary : nil
                walk.seekArrivals = random() < 0.1 ? 1 : 0
                walks.append(walk)
            }
        }
        return walks
    }

    func testWrite() throws {
        let lines = (0..<200).map { seed in
            EmakiBook(walks(seed), ledger: .init(), wishes: EmakiWishes(), now: EmakiWalks.day(28, of: 334)).leaves.map { leaf in
                let leftOut = leaf.decided.leftOut.map(\.rawValue).sorted().joined(separator: "+")
                return [leaf.scene.rawValue, leaf.visitor?.rawValue ?? "", leftOut].joined(separator: "/")
            }.joined(separator: " ")
        }
        try (lines.joined(separator: "\n") + "\n").write(toFile: "OUT/choices.txt", atomically: true, encoding: .utf8)
    }
}
