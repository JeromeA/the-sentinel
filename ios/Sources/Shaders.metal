#include <metal_stdlib>
using namespace metal;
struct Vertex { float4 position, first, second, boundary; };
struct Uniforms { float4x4 mvp, view; float4 options; };
struct Varying { float4 position [[position]]; float3 first, second, boundary; float range, terrain; };
vertex Varying sentinelVertex(uint index [[vertex_id]], constant Vertex *vertices [[buffer(0)]],
                              constant Uniforms &uniforms [[buffer(1)]]) {
    Vertex v=vertices[index]; Varying out;
    out.position=uniforms.mvp*v.position;
    out.range=length((uniforms.view*v.position).xyz)*uniforms.options.x;
    out.first=v.first.rgb;out.second=v.second.rgb;out.boundary=v.boundary.xyz;out.terrain=v.boundary.w;
    return out;
}
fragment float4 sentinelFragment(Varying in [[stage_in]]) {
    float3 pixels=in.boundary/max(fwidth(in.boundary),float3(.000001));
    float edge=1-clamp(.925-min(pixels.x,min(pixels.y,pixels.z)),0.0,1.0);
    float3 c=mix(in.first,in.second,in.terrain>.5?edge:.5);
    c*=1-smoothstep(14.0,65.0,in.range)*.65;
    return float4(select(c*12.92,1.055*pow(max(c,float3(0)),float3(1.0/2.4))-.055,c>.0031308),1);
}
