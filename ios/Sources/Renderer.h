#import <MetalKit/MetalKit.h>
#import "SentinelMath.h"

@interface SentinelRenderer : NSObject
- (instancetype)initWithView:(MTKView *)view meshes:(NSArray *)meshes error:(NSError **)error;
- (void)setWorld:(NSDictionary *)world;
- (void)drawState:(NSDictionary *)state
           screen:(NSString *)screen
           camera:(SMQuaternion)camera
             time:(double)time
           inView:(MTKView *)view;
@end
