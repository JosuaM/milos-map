#version 330
#extension GL_ARB_separate_shader_objects : require

// Die Karte raeumlich (ReliefPainter, core/Camera3d). Die Webseite zeichnet mit denselben Zahlen (s26map/raum.js, ECKEN).

layout(std140) uniform Kamera {
    vec4 Drehung;   // zwei Spalten: Bloecke ab der Bildmitte nach Bildkoordinaten
    vec4 Lage;      // Bildmitte x, y; Ebene; Kippung
    vec4 Stimmung;  // Pflanzen von oben (1 bis 0), Dunkelheit
};

layout(std140) uniform Stueck {
    vec4 Platz;     // Nordwestecke ab der Bildmitte (x, z), Bloecke je Kante, Bildpunkte je Block
    vec4 Bogen;     // Breite und Hoehe des Bildes, feinste bis groebste Stufe
};

layout(location = 0) in vec3 Ort;       // x, z, Hoehe
layout(location = 1) in vec3 Bildort;   // u, v in Bloecken, Kachel
layout(location = 2) in vec3 Licht;     // Helligkeit, Hoehe ueber dem Fuss der Wand, Tiefe unter Wasser

layout(location = 0) out vec2 uv;
layout(location = 1) out vec2 stelle;
layout(location = 2) out vec3 licht;
layout(location = 3) flat out float kachel;
layout(location = 4) flat out float deckung;

const float STEIL = 0.45, REST = 0.25;

void main() {
    float fern = step(199999.5, Bildort.z), vorn = step(99999.5, Bildort.z) - fern;
    bool dahinter = Bildort.z < -1.5;
    float h = dahinter ? 0.0 : Ort.z - Lage.z, t = h * Lage.w, d = t - STEIL;
    float w = d <= 0.0 ? 1.0 - t : 1.0 - STEIL - d / (1.0 + d / REST);
    vec2 ab = Ort.xy + Platz.xy;
    // Was hoeher liegt, ist naeher: Das Spiel zaehlt die Tiefe umgekehrt (1 ganz vorn).
    float z = dahinter ? 0.0005 : 0.5 + (h + vorn) / 1200.0;
#ifndef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    z = z * 2.0 - 1.0;
#endif
    gl_Position = vec4(Drehung.xy * ab.x + Drehung.zw * ab.y + Lage.xy * w, z * w, w);
    if (fern > 0.5 && Stimmung.x <= 0.0) gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
    uv = Bildort.xy;
    stelle = Ort.xy;
    kachel = Bildort.z - vorn * 100000.0 - fern * 200000.0;
    licht = Licht;
    deckung = fern > 0.5 ? Stimmung.x : 1.0;
}
