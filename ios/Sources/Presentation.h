#import <UIKit/UIKit.h>
#import <AVFoundation/AVFoundation.h>
@interface SentinelBackdrop : UIView
@property(nonatomic, copy) NSString *screen;
@property(nonatomic, strong) NSArray *mountains;
@end
@interface SentinelHUD : UIView
@property(nonatomic, copy) NSString *screen, *message;
@property(nonatomic, strong) NSDictionary *state;
@property(nonatomic) BOOL paused, calibrating, motionReady;
@property(nonatomic) double lossSeconds;
@end
@interface SentinelAudio : NSObject
@property(nonatomic) BOOL muted;
- (void)effect:(NSString *)name;
- (void)melody:(NSString *)name;
- (void)warning:(BOOL)active;
- (void)pause;
- (void)resume;
- (void)stop;
@end
