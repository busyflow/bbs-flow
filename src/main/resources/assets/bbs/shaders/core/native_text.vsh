#version 150

in vec3 Position;
in vec2 UV0;
in vec4 Color;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 texCoord0;
out vec4 vertexColor;
out float shadowFlag;

void main()
{
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);

    /* Shadow glyphs offset UV0.x by +2.0 so shadowed and foreground text share one GPU batch. */
    float isShadow = step(1.5, UV0.x);
    texCoord0 = vec2(UV0.x - isShadow * 2.0, UV0.y);
    vertexColor = Color;
    shadowFlag = isShadow;
}
