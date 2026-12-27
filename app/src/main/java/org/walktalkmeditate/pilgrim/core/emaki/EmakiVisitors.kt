// SPDX-License-Identifier: GPL-3.0-or-later
package org.walktalkmeditate.pilgrim.core.emaki

import org.walktalkmeditate.pilgrim.core.emaki.EmakiAnimal.Fill
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAnimal.Lift
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAnimal.LiftLine
import org.walktalkmeditate.pilgrim.core.emaki.EmakiAnimal.Line

/** The twelve visitors, stroke for stroke from `Pilgrim/Models/Emaki/EmakiAnimal+Visitors.swift:20-125@6b112a5`. */
internal val EmakiVisitor.animal: EmakiAnimal
    get() = when (this) {
        EmakiVisitor.OWL -> owl
        EmakiVisitor.HARE -> hare
        EmakiVisitor.CRANE -> crane
        EmakiVisitor.GOOSE -> goose
        EmakiVisitor.GOAT -> goat
        EmakiVisitor.CROW -> crow
        EmakiVisitor.FROG -> frog
        EmakiVisitor.FOX -> fox
        EmakiVisitor.KITE -> kite
        EmakiVisitor.DRAGONFLY -> dragonfly
        EmakiVisitor.DEER -> deer
        EmakiVisitor.TURTLE -> turtle
    }

private val owl = EmakiAnimal(
    Fill(
        "M50 14C31 14 24 30 25 50C26 74 38 90 50 92C62 90 74 74 75 50C76 30 69 14 50 14ZM30 26L44 14L24 4Z " +
            "M70 26L76 4L56 14Z",
        EmakiPigment.FAWN, 1.0,
    ),
    Fill("M27 44C24 62 32 82 42 88C36 74 33 58 34 46ZM73 44C76 62 68 82 58 88C64 74 67 58 66 46Z", EmakiPigment.SUMI, 0.9),
    Lift("M40 24A11 11 0 1 0 40.1 24ZM60 24A11 11 0 1 0 60.1 24Z", 0.92),
    Fill("M40 24A11 11 0 1 0 40.1 24ZM60 24A11 11 0 1 0 60.1 24Z", EmakiPigment.OCHRE, 0.8),
    Fill("M41 29.5A5.5 5.5 0 1 0 41.1 29.5ZM59 29.5A5.5 5.5 0 1 0 59.1 29.5ZM50 40L46 45L50 53L54 45Z", EmakiPigment.SUMI, 2.4),
    Line("M43 60l0 5M50 62l0 5M57 60l0 5M46 71l0 5M54 71l0 5M50 80l0 4", 2.0, EmakiPigment.SUMI, 1.4),
    Line("M43 90l-2 6M57 90l2 6", 4.0, EmakiPigment.SUMI, 1.6),
    Fill("M27 96C38 92 62 92 73 96L70 122L78 128L22 128L30 122Z", EmakiPigment.SUMI, 1.15),
    rise = 0.26,
)

private val hare = EmakiAnimal(
    Fill(
        "M20 95C6 82 10 58 30 52C44 48 56 51 62 45C64 38 70 34 77 36C87 39 93 47 90 52C87 57 79 57 75 58" +
            "C78 70 74 82 76 91L84 95L66 96L62 82C58 90 52 93 46 95ZM72 38C62 30 54 16 56 2C66 8 76 24 77 37Z " +
            "M77 37C73 26 72 12 78 0C85 12 86 27 82 38Z",
        EmakiPigment.FAWN, 0.95,
    ),
    Lift("M13 76A7 7 0 1 0 13.1 76ZM46 94C40 82 42 70 50 64C46 74 47 86 54 93Z", 0.55),
    Line("M24 94C20 78 30 66 42 68M60 11C66 18 71 28 73 35", 1.5, EmakiPigment.SUMI, 1.1),
    Fill("M80 42.5A2.6 2.6 0 1 0 80.1 42.5Z", EmakiPigment.SUMI, 3.0),
)

private val crane = EmakiAnimal(
    Line("M46 60L43 80L45 100M54 60L57 80L55 100M45 100l8 0M55 100l8 0", 1.7, EmakiPigment.SUMI, 2.0),
    Lift("M24 52C32 36 56 32 70 42C68 58 48 66 24 52Z", 0.97),
    Line("M24 52C32 36 56 32 70 42C68 58 48 66 24 52Z", 1.2, EmakiPigment.SUMI, 1.2),
    Fill("M36 50C24 46 12 54 6 74C16 66 20 66 18 76C26 66 30 66 30 72C36 62 44 58 46 54Z", EmakiPigment.SUMI, 2.2),
    Line("M66 44C84 36 64 24 73 11", 5.2, EmakiPigment.SUMI, 2.0),
    Lift("M73 6A5 5 0 1 0 73.1 6Z", 0.95),
    Line("M73 6A5 5 0 1 0 73.1 6Z", 0.9, EmakiPigment.SUMI, 1.2),
    Line("M77 11L95 15", 2.0, EmakiPigment.SUMI, 1.7),
    Fill("M68 8C70 2 77 2 78 7Z", EmakiPigment.HAT_RED, 1.8),
)

private val goose = EmakiAnimal(
    Fill(
        "M8 58C24 48 50 46 70 52C80 50 85 42 91 38C96 36 98 39 98 41L106 43L97 45C91 53 78 62 66 63" +
            "C46 66 24 64 8 58Z",
        EmakiPigment.FAWN, 0.9,
    ),
    Fill("M36 54C30 34 18 18 2 10C10 10 14 11 20 14C16 9 16 8 18 6C36 14 54 32 60 53Z", EmakiPigment.SUMI, 1.25),
    Fill("M50 52C54 34 62 18 78 4C76 14 76 14 80 14C74 28 68 40 66 53Z", EmakiPigment.SUMI, 0.75),
    Fill("M76 50C82 48 86 42 91 38C96 36 98 39 98 41L106 43L97 45C92 52 86 57 80 59Z", EmakiPigment.SUMI, 1.5),
    Fill("M8 58L0 53L4 60L0 64Z", EmakiPigment.SUMI, 1.2),
)

private val goat = EmakiAnimal(
    Fill(
        "M20 48C26 36 46 38 62 38C68 34 72 26 78 24C84 22 90 28 97 36C96 41 90 42 84 41C82 52 78 60 72 64" +
            "L72 78L74 94L67 94L65 78L62 68C52 72 42 72 36 68L34 80L36 94L29 94L27 80L25 66C19 62 17 54 20 48Z",
        EmakiPigment.SLATE, 0.42,
    ),
    Line(
        "M20 48C26 36 46 38 62 38C68 34 72 26 78 24C84 22 90 28 97 36C96 41 90 42 84 41C82 52 78 60 72 64" +
            "L72 78L74 94L67 94L65 78L62 68C52 72 42 72 36 68L34 80L36 94L29 94L27 80L25 66C19 62 17 54 20 48Z",
        1.5, EmakiPigment.SUMI, 1.5,
    ),
    Line("M58 70L58 94M42 71L43 94", 4.0, EmakiPigment.SUMI, 0.8),
    Line("M79 24C77 8 62 -2 50 8M82 24C82 6 70 -4 60 -3", 3.6, EmakiPigment.SUMI, 1.9),
    Line("M88 42C89 50 87 54 85 58M86 43C86 49 84 52 82 55", 1.7, EmakiPigment.SUMI, 1.4),
    Fill("M85 30A2 2 0 1 0 85.1 30Z", EmakiPigment.SUMI, 3.0),
    Fill("M4 100L14 93L82 93L98 100Z", EmakiPigment.SUMI, 1.1),
    Line("M20 48C14 46 14 42 16 40", 3.0, EmakiPigment.SUMI, 1.3),
)

private val crow = EmakiAnimal(
    Fill(
        "M4 74L34 54C42 36 56 28 68 28C74 21 85 22 87 30L100 37L87 39C87 56 74 72 56 73C44 75 30 72 6 82Z",
        EmakiPigment.SUMI, 2.3,
    ),
    Lift("M79 28.5A1.9 1.9 0 1 0 79.1 28.5Z", 0.9),
    Line("M20 72C34 68 48 60 58 46M26 74C40 72 54 66 64 54", 1.0, EmakiPigment.INDIGO, 0.1),
    Line("M54 73L52 92M62 72L62 92M46 92L68 93", 2.4, EmakiPigment.SUMI, 2.0),
)

private val frog = EmakiAnimal(
    Fill(
        "M12 90C8 72 26 60 42 50C52 38 60 33 68 33C70 23 82 23 84 33C94 38 97 47 90 53C82 59 77 63 77 72" +
            "L82 88L92 94L70 94L66 78C62 88 52 90 44 90L58 95L14 95Z",
        EmakiPigment.POND_GREEN, 1.0,
    ),
    Line("M20 88C20 74 34 66 48 70C56 74 54 84 44 90M72 50C80 52 88 50 93 46", 2.0, EmakiPigment.SUMI, 1.3),
    Lift("M77 26A4.6 4.6 0 1 0 77.1 26Z", 0.85),
    Fill("M78 28A2.8 2.8 0 1 0 78.1 28Z", EmakiPigment.SUMI, 3.0),
    Fill("M30 66A3 2.4 0 1 0 30.1 66ZM42 58A3 2.4 0 1 0 42.1 58ZM54 50A2.6 2 0 1 0 54.1 50Z", EmakiPigment.SUMI, 0.9),
)

private val fox = EmakiAnimal(
    Fill("M36 96C14 100 0 84 6 60C14 74 30 70 44 80Z", EmakiPigment.RUST_FUR, 1.35),
    Fill(
        "M36 95C28 78 38 60 50 50C54 42 52 34 55 28L53 8L64 19L75 9L77 25C82 30 90 36 98 42" +
            "C93 48 84 48 77 48C78 60 75 78 77 95L68 95L65 78L58 95Z",
        EmakiPigment.RUST_FUR, 1.35,
    ),
    Lift(
        "M6 60C4 68 5 74 8 79C12 77 14 74 14 70ZM98 42C92 40 84 42 77 48C84 48 93 48 98 42ZM66 50" +
            "C62 60 64 70 66 78C70 70 74 60 74 50Z",
        0.85,
    ),
    Fill(
        "M53 8L58 14L56 22ZM75 9L70 14L75 20ZM68 88L77 88L77 95L68 95ZM55 88L61 88L58 95L50 95Z " +
            "M96 40A2.4 2.4 0 1 0 96.1 40ZM75 31A2.3 2.3 0 1 0 75.1 31Z",
        EmakiPigment.SUMI, 2.2,
    ),
)

private val kite = EmakiAnimal(
    Fill(
        "M50 38C36 30 18 28 0 42L10 43L3 50L14 48L11 56L20 53C30 50 40 51 45 56L43 74L32 94L50 84L68 94" +
            "L57 74L55 56C60 51 70 50 80 53L89 56L86 48L97 50L90 43L100 42C82 28 64 30 50 38Z",
        EmakiPigment.FAWN, 1.35,
    ),
    Fill(
        "M0 42L10 43L3 50L14 48L11 56L20 53L26 44C18 40 8 40 0 42ZM100 42L90 43L97 50L86 48L89 56L80 53" +
            "L74 44C82 40 92 40 100 42Z",
        EmakiPigment.SUMI, 1.4,
    ),
    Fill("M50 28C45 28 44 36 46 42L54 42C56 36 55 28 50 28ZM50 25L48 30L52 30Z", EmakiPigment.SUMI, 1.2),
    Lift("M27 43C30 41 35 42 37 45L30 49ZM73 43C70 41 65 42 63 45L70 49Z", 0.5),
    Line("M38 90L46 76M62 90L54 76M50 84L50 72", 1.1, EmakiPigment.SUMI, 1.2),
)

private val dragonfly = EmakiAnimal(
    Lift("M52 36C34 14 14 6 4 12C2 22 26 34 50 40ZM56 36C66 12 84 0 95 4C98 16 78 32 58 40Z", 0.55),
    Fill(
        "M52 36C34 14 14 6 4 12C2 22 26 34 50 40ZM56 36C66 12 84 0 95 4C98 16 78 32 58 40ZM50 42" +
            "C30 38 10 42 4 52C12 60 34 54 52 46ZM58 42C76 34 94 36 99 45C94 54 74 54 58 47Z",
        EmakiPigment.SLATE, 0.24,
    ),
    Line(
        "M52 36C34 14 14 6 4 12C2 22 26 34 50 40ZM56 36C66 12 84 0 95 4C98 16 78 32 58 40ZM50 42" +
            "C30 38 10 42 4 52C12 60 34 54 52 46ZM58 42C76 34 94 36 99 45C94 54 74 54 58 47Z",
        0.9, EmakiPigment.SUMI, 1.2,
    ),
    Line("M52 38C38 26 22 16 8 14M57 38C68 22 82 10 93 8M51 44C36 44 20 48 8 52M58 44C72 42 86 42 96 46", 0.6, EmakiPigment.SUMI, 0.9),
    Line("M54 46C52 62 46 80 38 99", 4.2, EmakiPigment.HAT_RED, 1.35),
    Line("M55 32L54 48", 9.0, EmakiPigment.HAT_RED, 1.35),
    Fill("M52 23A6 5 0 1 0 52.1 23ZM60 23A6 5 0 1 0 60.1 23Z", EmakiPigment.HAT_RED, 1.9),
)

private val deer = EmakiAnimal(
    Fill(
        "M18 50C24 41 46 44 58 43C65 38 67 30 68 22L60 15L71 17C78 15 88 22 96 28C94 33 86 33 80 31" +
            "C80 44 78 54 71 61L70 78L72 98L67 98L65 78L63 65C52 67 44 66 37 63L32 78L33 98L28 98L27 78L25 63" +
            "C18 60 15 55 18 50Z",
        EmakiPigment.FAWN, 1.0,
    ),
    Line("M58 65L57 98M41 65L43 98", 3.0, EmakiPigment.FAWN, 1.3),
    Line("M72 17C66 6 60 2 62 -12M66 5L54 -2M75 16C76 4 82 0 80 -14M77 4L89 -4", 2.2, EmakiPigment.SUMI, 1.8),
    Lift("M17 50C12 50 11 56 14 60C18 58 20 55 20 52Z", 0.85),
    Lift(
        "M28 50A1.8 1.8 0 1 0 28.1 50ZM36 54A1.8 1.8 0 1 0 36.1 54ZM43 49A1.8 1.8 0 1 0 43.1 49Z " +
            "M50 54A1.8 1.8 0 1 0 50.1 54ZM30 57A1.6 1.6 0 1 0 30.1 57ZM57 49A1.7 1.7 0 1 0 57.1 49Z",
        0.75,
    ),
    Fill("M80 22A2 2 0 1 0 80.1 22ZM95 27A2 2 0 1 0 95.1 27Z", EmakiPigment.SUMI, 3.0),
)

private val turtle = EmakiAnimal(
    Fill(
        "M80 74C86 58 100 58 100 68C100 76 92 80 82 82ZM28 78L18 94L34 95L42 80ZM62 80L68 95L84 93L76 76Z " +
            "M16 80L4 86L16 84Z",
        EmakiPigment.POND_GREEN, 0.95,
    ),
    Fill("M12 80C14 52 36 40 52 41C72 42 86 58 87 80C64 86 34 86 12 80Z", EmakiPigment.SUMI.blended(EmakiPigment.MOSS, 0.5), 1.45),
    LiftLine(
        "M12 78C34 84 66 84 87 78M36 48L30 62L40 74L60 74L70 62L63 47M30 62L15 66M70 62L85 66M40 74L36 82" +
            "M60 74L64 82M36 48L30 45M63 47L70 48",
        1.6, 0.75,
    ),
    Fill("M93 64A1.9 1.9 0 1 0 93.1 64Z", EmakiPigment.SUMI, 3.0),
)
