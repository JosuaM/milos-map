#version 330
#extension GL_ARB_separate_shader_objects : require

// Die Webseite faerbt mit denselben Zahlen (s26map/raum.js, PUNKTE). KLAR: Durchscheinendes (Glas, Wasser), sonst Festes.

layout(std140) uniform Kamera {
    vec4 Drehung;
    vec4 Lage;
    vec4 Stimmung;
};

layout(std140) uniform Stueck {
    vec4 Platz;
    vec4 Bogen;
};

uniform sampler2D Bild;
uniform sampler2D Lampen;

layout(location = 0) in vec2 uv;
layout(location = 1) in vec2 stelle;
layout(location = 2) in vec3 licht;
layout(location = 3) flat in float kachel;
layout(location = 4) flat in float deckung;

layout(location = 0) out vec4 farbe;

// Alle Blockbilder stehen in einem Bild. Jedes wiederholt sich fuer sich, und verkleinert mischt sich keins ins naechste.
vec4 holen(vec2 wo, float stufe, vec2 ecke, float kante, bool wiederholt) {
    float px = Platz.w, rand = 0.5 * exp2(ceil(stufe));
    vec2 p = clamp((wiederholt ? fract(wo) : wo) * px, vec2(rand), vec2(kante - rand));
    return textureLod(Bild, (ecke + p) / Bogen.xy, stufe);
}

// Schraeg gesehene Waende bleiben scharf: bis zu vier Proben entlang der gestauchten Richtung.
vec4 bildpunkt() {
    float px = Platz.w, breit = Platz.z * px;
    bool flach = kachel < -0.5;
    float nummer = floor(kachel + 0.5), zeile = floor(nummer / Platz.z);
    vec2 ecke = flach ? vec2(0.0) : vec2((nummer - zeile * Platz.z) * px, breit + zeile * px);
    vec2 dx = dFdx(uv) * px, dy = dFdy(uv) * px;
    float a = length(dx), b = length(dy), gross = max(a, b), klein = max(min(a, b), max(1.0, gross / 4.0));
    float zahl = clamp(ceil(gross / klein - 0.05), 1.0, 4.0), stufe = clamp(log2(max(gross / zahl, 1.0)) - 0.75, 0.0, Bogen.w); // etwas schärfer als rechnerisch: sonst mischt sich die halbe Auflösung dazu
    vec2 lang = (a > b ? dx : dy) / px;
    vec4 summe = vec4(0.0);
    for (float i = 0.0; i < zahl; i += 1.0) summe += holen(uv + lang * ((i + 0.5) / zahl - 0.5), stufe, ecke, flach ? breit : px, !flach);
    return summe / zahl;
}

void main() {
    if (kachel < -1.5) {
        farbe = vec4(0.075, 0.085, 0.11, 1.0);
        return;
    }
    vec4 f = bildpunkt();   // die Farben sind schon mit ihrer Deckung malgenommen
#ifdef KLAR
    f *= deckung;
#else
    if (f.a < 0.45) discard;
    f = vec4(f.rgb / f.a, 1.0);
#endif
    float fuss = 1.0 - 0.24 * (1.0 - smoothstep(0.0, 1.0, licht.y));   // wo eine Wand aufsteht, faellt weniger Licht hin
    vec3 c = f.rgb * licht.x * fuss;
    // Unter Wasser schluckt jeder Block Tiefe Licht, Rot zuerst: So sieht man, wo ein See tiefer wird.
    float tiefe = max(0.0, licht.z);
    c *= vec3(0.24, 0.32, 0.38) + vec3(0.76, 0.68, 0.62) * exp(-tiefe * vec3(0.19, 0.14, 0.11));
    // Nacht: dieselben Farben wie core/Glow.
    float lampe = texture(Lampen, (stelle + 1.0) / (Platz.z + 2.0)).r;
    c *= mix(vec3(1.0), mix(vec3(0.42, 0.44, 0.64), vec3(1.0, 0.95, 0.78), lampe), Stimmung.y);
    farbe = vec4(c, f.a);
}
