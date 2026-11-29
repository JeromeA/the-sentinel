#import "Renderer.h"
#import <simd/simd.h>

typedef struct {
    vector_float4 position, first, second, boundary;
} Vertex;

typedef struct {
    matrix_float4x4 mvp, view;
    vector_float4 options;
} Uniforms;

_Static_assert(sizeof(Vertex) == 64, "Metal vertex layout must match Shaders.metal");
_Static_assert(sizeof(Uniforms) == 144, "Metal uniform layout must match Shaders.metal");

static const int Land[16][3] = {{0, 0, 0},    {39, 39, 63}, {63, 63, 63}, {0, 63, 0},
                                {0, 31, 0},   {23, 55, 23}, {63, 0, 0},   {0, 15, 39},
                                {0, 63, 0},   {63, 63, 0},  {39, 0, 39},  {23, 47, 47},
                                {39, 39, 63}, {31, 15, 0},  {63, 63, 63}, {0, 0, 23}};
static const int Title[16][3] = {{0, 0, 0},    {0, 39, 23},  {23, 63, 63}, {31, 31, 55},
                                 {39, 15, 15}, {15, 15, 39}, {55, 31, 31}, {0, 0, 31},
                                 {15, 15, 39}, {39, 39, 15}, {0, 0, 23},   {0, 0, 15},
                                 {15, 15, 55}, {0, 0, 15},   {47, 47, 47}, {55, 55, 23}};
static const int Variants[8][3][3] = {
    {{0, 39, 39}, {63, 63, 63}, {0, 63, 0}},    {{39, 0, 39}, {39, 63, 63}, {63, 63, 39}},
    {{0, 39, 39}, {63, 47, 47}, {39, 63, 63}},  {{55, 23, 0}, {63, 63, 63}, {63, 63, 39}},
    {{23, 23, 63}, {39, 63, 63}, {63, 63, 63}}, {{63, 0, 0}, {63, 63, 39}, {63, 47, 47}},
    {{39, 0, 39}, {63, 39, 63}, {63, 63, 63}},  {{23, 23, 63}, {63, 0, 0}, {63, 63, 0}}};

static vector_float4 Color(int index, BOOL title, int variant) {
    const int *rgb = title                      ? Title[index]
                     : index >= 1 && index <= 3 ? Variants[variant & 7][index - 1]
                                                : Land[index];
    vector_float4 c = {0, 0, 0, 1};
    for (int i = 0; i < 3; i++) {
        float n = ((rgb[i] << 2) | (rgb[i] >> 4)) / 255.f;
        c[i] = n <= .04045 ? n / 12.92 : powf((n + .055) / 1.055, 2.4);
    }
    return c;
}

static matrix_float4x4 Perspective(float fov, float aspect) {
    float sy = 1 / tanf(fov / 2), z = 150 / (.015 - 150);
    return (matrix_float4x4){{{sy / aspect, 0, 0, 0}, {0, sy, 0, 0}, {0, 0, z, -1}, {0, 0, z * .015, 0}}};
}

static matrix_float4x4 Look(vector_float3 eye, vector_float3 target) {
    vector_float3 back = simd_normalize(eye - target),
                  right = simd_normalize(simd_cross((vector_float3){0, 1, 0}, back)),
                  up = simd_cross(back, right);
    return (matrix_float4x4){{{right.x, up.x, back.x, 0},
                              {right.y, up.y, back.y, 0},
                              {right.z, up.z, back.z, 0},
                              {-simd_dot(right, eye), -simd_dot(up, eye), -simd_dot(back, eye), 1}}};
}

static matrix_float4x4 CameraView(SMQuaternion camera, vector_float3 eye) {
    SMVector r = SMRotate(camera, (SMVector){1, 0, 0}), u = SMRotate(camera, (SMVector){0, 1, 0}),
             b = SMRotate(camera, (SMVector){0, 0, 1});
    vector_float3 right = {r.x, r.y, r.z}, up = {u.x, u.y, u.z}, back = {b.x, b.y, b.z};
    return (matrix_float4x4){{{right.x, up.x, back.x, 0},
                              {right.y, up.y, back.y, 0},
                              {right.z, up.z, back.z, 0},
                              {-simd_dot(right, eye), -simd_dot(up, eye), -simd_dot(back, eye), 1}}};
}

@implementation SentinelRenderer {
    id<MTLDevice> _device;
    id<MTLCommandQueue> _queue;
    id<MTLRenderPipelineState> _pipeline;
    id<MTLDepthStencilState> _depth;
    NSArray *_meshes, *_terrain;
    NSMutableData *_vertices;
    double _shownYaw[64], _targetYaw[64], _fromYaw[64], _deltaYaw[64], _started[64];
    int _shownModel[64], _variant;
}

- (instancetype)initWithView:(MTKView *)view meshes:(NSArray *)meshes error:(NSError **)error {
    if (!(self = [super init]))
        return nil;
    _device = view.device;
    _queue = [_device newCommandQueue];
    _meshes = meshes;
    _vertices = [NSMutableData data];
    view.colorPixelFormat = MTLPixelFormatBGRA8Unorm;
    view.depthStencilPixelFormat = MTLPixelFormatDepth32Float;
    view.clearColor = MTLClearColorMake(0, 0, 0, 0);
    view.opaque = NO;
    view.backgroundColor = UIColor.clearColor;
    id<MTLLibrary> library = [_device newDefaultLibrary];
    if (!library) {
        if (error)
            *error =
                [NSError errorWithDomain:@"Sentinel"
                                    code:1
                                userInfo:@{NSLocalizedDescriptionKey : @"Metal shader library is missing"}];
        return nil;
    }
    MTLRenderPipelineDescriptor *p = [MTLRenderPipelineDescriptor new];
    p.vertexFunction = [library newFunctionWithName:@"sentinelVertex"];
    p.fragmentFunction = [library newFunctionWithName:@"sentinelFragment"];
    p.colorAttachments[0].pixelFormat = view.colorPixelFormat;
    p.depthAttachmentPixelFormat = view.depthStencilPixelFormat;
    _pipeline = [_device newRenderPipelineStateWithDescriptor:p error:error];
    if (!_pipeline)
        return nil;
    MTLDepthStencilDescriptor *depth = [MTLDepthStencilDescriptor new];
    depth.depthCompareFunction = MTLCompareFunctionLess;
    depth.depthWriteEnabled = YES;
    _depth = [_device newDepthStencilStateWithDescriptor:depth];
    return self;
}

- (void)setWorld:(NSDictionary *)world {
    _terrain = world[@"terrain"];
    _variant = MAX(0, [world[@"sentryCount"] intValue] - 1) & 7;
    for (int i = 0; i < 64; i++)
        _shownModel[i] = -1;
}

- (void)appendTriangle:(NSArray *)points
                 first:(int)first
                second:(int)second
                hidden:(int)hidden
               terrain:(BOOL)terrain
                 title:(BOOL)title {
    for (int i = 0; i < 3; i++) {
        NSArray *p = points[i];
        Vertex v = {0};
        v.position = (vector_float4){[p[0] floatValue], [p[1] floatValue], [p[2] floatValue], 1};
        v.first = Color(first, title, _variant);
        v.second = Color(second, title, _variant);
        for (int e = 0; e < 3; e++)
            v.boundary[e] = (e == i || e == hidden) ? 1 : 0;
        v.boundary.w = terrain;
        [_vertices appendBytes:&v length:sizeof(v)];
    }
}

- (void)appendModel:(int)model x:(double)x y:(double)y z:(double)z yaw:(double)yaw title:(BOOL)title {
    if (model < 0 || model >= _meshes.count)
        return;
    NSDictionary *mesh = _meshes[model];
    NSArray *vertices = mesh[@"vertices"], *faces = mesh[@"faces"], *pairs = mesh[@"pairs"];
    NSMutableArray *points = [NSMutableArray arrayWithCapacity:vertices.count];
    double c = cos(yaw), s = sin(yaw);
    for (NSArray *v in vertices) {
        double a = [v[0] doubleValue], b = [v[2] doubleValue];
        [points addObject:@[ @(c * a + s * b + x), @([v[1] doubleValue] + y), @(-s * a + c * b + z) ]];
    }
    for (NSUInteger f = 0; f < faces.count; f++) {
        NSArray *face = faces[f];
        int a = [pairs[f][0] intValue], b = [pairs[f][1] intValue];
        if (title) {
            int color = b;
            if (model == 5) {
                if (color == 9)
                    color = 15;
                if (f == 15)
                    color = 4;
            } else {
                if (f == 2)
                    color = 3;
                if (f == 6)
                    color = 2;
                if (f == 7)
                    color = 8;
            }
            a = b = color;
        }
        for (NSUInteger k = 1; k + 1 < face.count; k++)
            [self appendTriangle:@[
                points [[face [0] unsignedIntegerValue]], points [[face [k] unsignedIntegerValue]],
                points [[face [k + 1] unsignedIntegerValue]]
            ]
                           first:a
                          second:b
                          hidden:-1
                         terrain:NO
                           title:title];
    }
}

- (void)drawState:(NSDictionary *)state
           screen:(NSString *)screen
           camera:(SMQuaternion)camera
             time:(double)time
           inView:(MTKView *)view {
    MTLRenderPassDescriptor *pass = view.currentRenderPassDescriptor;
    id<CAMetalDrawable> drawable = view.currentDrawable;
    if (!pass || !drawable)
        return;
    [_vertices setLength:0];
    float aspect = view.drawableSize.width / MAX(1, view.drawableSize.height);
    matrix_float4x4 projection = Perspective(62 * SMTau / 360, aspect), matrix = matrix_identity_float4x4;
    BOOL welcome = [screen isEqual:@"welcome"], lost = [screen isEqual:@"lost"],
         playing = [screen isEqual:@"playing"];
    if (welcome) {
        projection = Perspective(2 * atan(100 / (91.8 * 5.73)), aspect);
        projection.columns[2].x = -.8;
        projection.columns[2].y = .565;
        double elapsed = MAX(0, time - .2), angle = 40. / 256 * SMTau, offset = 0;
        if (elapsed < .4)
            offset = -angle * (1 - elapsed / .4);
        else if (elapsed < .7) {
            double t = (elapsed - .4) / .3;
            offset = .5 * angle * .3 / (.4 * SMTau) * exp(-2 * t) * sin(t * SMTau) * pow(1 - t, 2);
        }
        [self appendModel:5 x:0 y:.875 z:-5.73 yaw:2.806 + offset title:YES];
        [self appendModel:6 x:0 y:-.125 z:-5.73 yaw:-.35 title:YES];
    } else if (lost) {
        matrix = Look((vector_float3){0, -.05, 2.15}, (vector_float3){0, -.32, 0});
        [self appendModel:[state[@"lossModel"] intValue] x:0 y:0 z:0 yaw:SMTau / 2 title:NO];
    } else {
        NSDictionary *p = state[@"player"];
        if (playing)
            matrix = CameraView(camera, (vector_float3){[p[@"x"] floatValue] + .5,
                                                        [p[@"elevation"] floatValue],
                                                        -[p[@"y"] floatValue] - .5});
        else {
            double angle = time * .07;
            matrix = Look((vector_float3){15.5 + sin(angle) * 27, 29, -15.5 + cos(angle) * 27},
                          (vector_float3){15.5, 4, -15.5});
        }
        static const int first[16] = {3, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1};
        static const int fills[16][2] = {{3, 3}, {0, 0}, {0, 2}, {2, 0}, {2, 0}, {2, 2}, {0, 2}, {2, 0},
                                         {1, 1}, {0, 0}, {2, 0}, {0, 2}, {0, 0}, {2, 2}, {2, 2}, {0, 2}};
        for (NSDictionary *t in _terrain) {
            int shape = [t[@"shape"] intValue],
                a = shape                                             ? first[shape]
                    : (([t[@"x"] intValue] ^ [t[@"y"] intValue]) & 1) ? 1
                                                                      : 3,
                b = shape ? fills[shape] [[t [@"t"] intValue]] : a;
            [self appendTriangle:t[@"points"]
                           first:a
                          second:b
                          hidden:[t[@"hidden"] intValue]
                         terrain:YES
                           title:NO];
        }
        for (NSDictionary *o in state[@"objects"]) {
            int index = [o[@"id"] intValue], model = [o[@"model"] intValue];
            if (playing && index == [state[@"playerId"] intValue])
                continue;
            if (index < 0 || index >= 64)
                continue;
            double target = -[o[@"headingTurns"] doubleValue] * SMTau;
            if (_shownModel[index] != model) {
                _shownModel[index] = model;
                _shownYaw[index] = _targetYaw[index] = target;
                _deltaYaw[index] = 0;
            }
            if (target != _targetYaw[index] && (model == 1 || model == 5)) {
                _fromYaw[index] = _shownYaw[index];
                _deltaYaw[index] = atan2(sin(target - _shownYaw[index]), cos(target - _shownYaw[index]));
                _started[index] = time;
            }
            _targetYaw[index] = target;
            _shownYaw[index] =
                (model == 1 || model == 5)
                    ? _fromYaw[index] + _deltaYaw[index] * MIN(1, (time - _started[index]) / .256)
                    : target;
            if (_deltaYaw[index] == 0)
                _shownYaw[index] = target;
            [self appendModel:model
                            x:[o[@"x"] doubleValue] + .5
                            y:[o[@"elevation"] doubleValue]
                            z:-[o[@"y"] doubleValue] - .5
                          yaw:_shownYaw[index]
                        title:NO];
        }
    }
    if (!_vertices.length)
        return;
    id<MTLBuffer> vertices = [_device newBufferWithBytes:_vertices.bytes
                                                  length:_vertices.length
                                                 options:MTLResourceStorageModeShared];
    Uniforms uniforms = {simd_mul(projection, matrix), matrix, {welcome || lost ? 0 : 1, 0, 0, 0}};
    id<MTLCommandBuffer> command = [_queue commandBuffer];
    id<MTLRenderCommandEncoder> encoder = [command renderCommandEncoderWithDescriptor:pass];
    [encoder setRenderPipelineState:_pipeline];
    [encoder setDepthStencilState:_depth];
    [encoder setCullMode:MTLCullModeNone];
    [encoder setVertexBuffer:vertices offset:0 atIndex:0];
    [encoder setVertexBytes:&uniforms length:sizeof(uniforms) atIndex:1];
    [encoder drawPrimitives:MTLPrimitiveTypeTriangle
                vertexStart:0
                vertexCount:_vertices.length / sizeof(Vertex)];
    [encoder endEncoding];
    [command presentDrawable:drawable];
    [command commit];
}

@end
