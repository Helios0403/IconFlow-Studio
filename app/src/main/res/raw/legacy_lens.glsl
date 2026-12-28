precision mediump float;
uniform sampler2D wallpaper;
uniform sampler2D field;
uniform vec2 origin;
uniform vec2 extent;
uniform vec4 geometry;
uniform vec4 optical;
varying vec2 coord;


void main() {
    vec2 p=(coord-0.5)/0.445;
    vec3 sampleData=texture2D(field,coord).rgb*255.0;
    float d=(32.0-sampleData.b)/420.0;
    if(d>=0.0) {gl_FragColor=vec4(0.0);return;}
    vec2 normal=(sampleData.rg-128.0)/127.0;
    float lens=smoothstep(-0.09-geometry.z*0.42,0.0,d);
    float fresnel=lens*lens*lens;
    vec2 bend=normal*(lens*optical.x*0.14+fresnel*optical.y*0.06)+p*optical.x*0.025;
    vec2 uv=origin+(coord-bend)*extent;
    vec2 blur=extent*optical.z*0.08;
    vec4 col=texture2D(wallpaper,uv)*0.20;
    for(int i=0;i<8;i++){
        float a=float(i)*2.399963;
        col+=texture2D(wallpaper,uv+vec2(cos(a),sin(a))*blur*sqrt((float(i)+1.0)/8.0))*0.10;
    }
    vec2 fringe=normal*optical.w*fresnel*extent*0.018;
    col.r=mix(col.r,texture2D(wallpaper,uv+fringe).r,optical.w*lens);
    col.b=mix(col.b,texture2D(wallpaper,uv-fringe).b,optical.w*lens);
    gl_FragColor=col*clamp(-d*72.0,0.0,1.0);
}
