#import "Presentation.h"

static UIColor *RGB(int rgb) {
    return [UIColor colorWithRed:((rgb >> 16) & 255) / 255.
                           green:((rgb >> 8) & 255) / 255.
                            blue:(rgb & 255) / 255.
                           alpha:1];
}

static void Text(NSString *text, CGRect box, int color, CGFloat size, BOOL centered) {
    NSMutableParagraphStyle *style = [NSMutableParagraphStyle new];
    style.alignment = centered ? NSTextAlignmentCenter : NSTextAlignmentLeft;
    [text drawInRect:box
        withAttributes:@{
            NSFontAttributeName : [UIFont monospacedSystemFontOfSize:size weight:UIFontWeightSemibold],
            NSForegroundColorAttributeName : RGB(color),
            NSParagraphStyleAttributeName : style
        }];
}

@implementation SentinelBackdrop

- (void)drawRect:(CGRect)rect {
    CGContextRef c = UIGraphicsGetCurrentContext();
    CGFloat w = self.bounds.size.width, h = self.bounds.size.height;
    BOOL preview = [self.screen isEqual:@"preview"] || [self.screen isEqual:@"overview"];
    NSArray *colors =
        @[ (__bridge id)RGB(0x000008).CGColor, (__bridge id)RGB(preview ? 0x000008 : 0x00007d).CGColor ];
    CGColorSpaceRef space = CGColorSpaceCreateDeviceRGB();
    CGGradientRef gradient = CGGradientCreateWithColors(space, (__bridge CFArrayRef)colors, NULL);
    CGContextDrawLinearGradient(c, gradient, CGPointZero, CGPointMake(0, h), 0);
    CGGradientRelease(gradient);
    CGColorSpaceRelease(space);
    if (preview) {
        uint32_t random = 0x75843239;
        [RGB(0xa0a0a0) setFill];
        for (int i = 0; i < 150; i++) {
            random *= 5;
            unsigned at = random >> 16;
            if (at < 64000)
                UIRectFill(
                    CGRectMake((at % 320) * w / 320, (at / 320) * h / 200, MAX(1, w / 640), MAX(1, h / 400)));
        }
    }
    if ([self.screen isEqual:@"welcome"]) {
        CGContextSaveGState(c);
        CGContextScaleCTM(c, w / 320, h / 200);
        for (NSDictionary *shape in self.mountains) {
            NSArray *points = shape[@"points"];
            UIBezierPath *path = [UIBezierPath bezierPath];
            BOOL first = YES;
            for (NSArray *p in points) {
                CGPoint point = CGPointMake([p[0] doubleValue], [p[1] doubleValue]);
                if (first) {
                    [path moveToPoint:point];
                    first = NO;
                } else
                    [path addLineToPoint:point];
            }
            [path closePath];
            NSString *fill = shape[@"fill"];
            if ([fill hasPrefix:@"#"]) {
                unsigned value = 0;
                [[NSScanner scannerWithString:[fill substringFromIndex:1]] scanHexInt:&value];
                [RGB(value) setFill];
                [path fill];
            } else {
                CGContextSaveGState(c);
                [path addClip];
                BOOL snow = [fill containsString:@"snow"];
                NSArray *stops = @[
                    (__bridge id)RGB(snow ? 0xd1d8dc : 0x182432).CGColor,
                    (__bridge id)RGB(snow ? 0x667887 : 0x03060c).CGColor
                ];
                CGColorSpaceRef s = CGColorSpaceCreateDeviceRGB();
                CGGradientRef g = CGGradientCreateWithColors(s, (__bridge CFArrayRef)stops, NULL);
                CGContextDrawLinearGradient(
                    c, g, CGPointMake(0, snow ? 156 : 155), CGPointMake(0, snow ? 180 : 200),
                    kCGGradientDrawsBeforeStartLocation | kCGGradientDrawsAfterEndLocation);
                CGGradientRelease(g);
                CGColorSpaceRelease(s);
                CGContextRestoreGState(c);
            }
        }
        CGContextRestoreGState(c);
    }
}

@end
@implementation SentinelHUD {
    NSDictionary *_energyIcons;
}

- (instancetype)initWithFrame:(CGRect)frame {
    if ((self = [super initWithFrame:frame])) {
        self.opaque = NO;
        self.userInteractionEnabled = NO;
        NSMutableDictionary *icons = [NSMutableDictionary dictionary];
        for (NSString *name in @[ @"golden_robot", @"robot", @"boulder", @"tree" ]) {
            NSString *path = [NSBundle.mainBundle pathForResource:[@"energy-" stringByAppendingString:name]
                                                           ofType:@"png"
                                                      inDirectory:@"GameAssets"];
            UIImage *image = path ? [UIImage imageWithContentsOfFile:path] : nil;
            if (image)
                icons[name] = image;
        }
        _energyIcons = icons;
    }
    return self;
}

- (void)drawRect:(CGRect)rect {
    CGFloat w = self.bounds.size.width, h = self.bounds.size.height;
    NSDictionary *s = self.state;
    NSString *screen = self.screen;
    if ([screen isEqual:@"welcome"]) {
        Text(@"THE SENTINEL REMASTER", CGRectMake(0, h - 65, w, 28), 0x55ffff, 24, YES);
        Text(@"TAP TO BEGIN", CGRectMake(0, h - 30, w, 22), 0xffffff, 15, YES);
        return;
    }
    BOOL preview = [screen isEqual:@"preview"], lost = [screen isEqual:@"lost"],
         playing = [screen isEqual:@"playing"];
    if (preview) {
        Text([NSString stringWithFormat:@"LANDSCAPE %04d", [s[@"number"] intValue]],
             CGRectMake(self.safeAreaInsets.left + 12, 8, w - self.safeAreaInsets.left - 24, 24), 0xffffff,
             16, NO);
        Text(self.calibrating   ? @"HOLD THE PHONE HORIZONTALLY"
             : self.motionReady ? @"TAP TO ENTER YOUR ROBOT"
                                : @"WAITING FOR MOTION SENSOR",
             CGRectMake(0, h - 61, w, 26), 0xffff55, 18, YES);
        Text(self.calibrating ? @"POINT STRAIGHT AHEAD AND HOLD STEADY" : @"MOVE THE PHONE TO LOOK AND AIM",
             CGRectMake(0, h - 32, w, 24), 0xffffff, 13, YES);
    } else if (lost) {
        double t = MAX(0, MIN(1, (self.lossSeconds - 1) / 2));
        [[UIColor colorWithWhite:0 alpha:t * t * (3 - 2 * t)] setFill];
        UIRectFill(self.bounds);
        Text(s[@"lossReason"] ?: @"YOU HAVE BEEN ABSORBED", CGRectMake(20, h - 75, w - 40, 36), 0xdddddd, 16,
             YES);
        Text(@"TAP TO RETRY", CGRectMake(0, h - 30, w, 25), 0xffffff, 14, YES);
    } else {
        [UIColor.blackColor setFill];
        UIRectFill(CGRectMake(0, 0, w, 32));
        CGFloat x = self.safeAreaInsets.left + 8;
        int remaining = [s[@"energy"] intValue];
        int denomination[4] = {15, 3, 2, 1};
        NSArray *names = @[ @"golden_robot", @"robot", @"boulder", @"tree" ];
        CGContextSetInterpolationQuality(UIGraphicsGetCurrentContext(), kCGInterpolationNone);
        for (int i = 0; i < 4; i++)
            while (remaining >= denomination[i]) {
                UIImage *icon = _energyIcons[names[i]];
                CGFloat width = icon.size.width * 2;
                [icon drawInRect:CGRectMake(x, 8, width, 16)];
                x += width + 2;
                remaining -= denomination[i];
            }
        Text([NSString stringWithFormat:@"%d", [s[@"energy"] intValue]], CGRectMake(x + 8, 7, 50, 24),
             0xffff55, 17, NO);
        Text(@"SEEN", CGRectMake(w - self.safeAreaInsets.right - 203, 9, 50, 20), 0xaaaaaa, 12, NO);
        [RGB(0x444444) setFill];
        UIRectFill(CGRectMake(w - self.safeAreaInsets.right - 148, 6, 140, 20));
        [RGB(0x111111) setFill];
        UIRectFill(CGRectMake(w - self.safeAreaInsets.right - 146, 8, 136, 16));
        double warning = [s[@"warning"] doubleValue];
        uint32_t random = ([s[@"ticks"] unsignedIntValue] + 1) * 0x75843239;
        [RGB(0xffff55) setFill];
        for (int block = 0; block < (warning > .5 ? 4 : warning > 0 ? 2 : 0); block++)
            for (int y = 0; y < 4; y++)
                for (int half = 0; half < 2; half++) {
                    random *= 5;
                    UIRectFill(CGRectMake(w - self.safeAreaInsets.right - 146 + block * 34 + half * 16 +
                                              ((random >> 16) & 3) * 3,
                                          8 + y * 4, 3, 3));
                }
        if (playing && !self.paused) {
            UIColor *color = RGB([s[@"valid"] boolValue] ? 0x55ffff : 0xffffff);
            [color setFill];
            int d[4][2] = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
            for (int i = 0; i < 4; i++) {
                float dx = d[i][0], dy = d[i][1], cx = w / 2, cy = h / 2, bx = cx + dx * 9, by = cy + dy * 9;
                UIBezierPath *p = [UIBezierPath bezierPath];
                [p moveToPoint:CGPointMake(cx + dx * 2, cy + dy * 2)];
                [p addLineToPoint:CGPointMake(bx - dy * 2, by + dx * 2)];
                [p addLineToPoint:CGPointMake(bx + dy * 2, by - dx * 2)];
                [p closePath];
                [p fill];
            }
            Text(s[@"target"] ?: @"", CGRectMake(w / 2 - 160, h / 2 + 28, 320, 22),
                 [s[@"valid"] boolValue] ? 0x55ffff : 0xaaaaaa, 13, YES);
        } else if (!self.paused)
            Text(@"OVERVIEW — TAP MAP TO RETURN", CGRectMake(0, h - 32, w, 24), 0xffff55, 15, YES);
    }
    if (self.message.length)
        Text(self.message, CGRectMake(w / 2 - 250, 90, 500, 42), 0xffff55, 14, YES);
    if (self.paused) {
        [[UIColor colorWithWhite:0 alpha:.6] setFill];
        UIRectFill(self.bounds);
        Text(@"PAUSED", CGRectMake(0, h / 2 - 20, w, 44), 0x55ffff, 30, YES);
    }
}

@end
@implementation SentinelAudio {
    NSMutableArray<AVAudioPlayer *> *_voices, *_paused;
    AVAudioPlayer *_music, *_warning;
    BOOL _suspended;
}

- (instancetype)init {
    if ((self = [super init])) {
        _voices = [NSMutableArray array];
        _paused = [NSMutableArray array];
        [[AVAudioSession sharedInstance] setCategory:AVAudioSessionCategoryAmbient error:nil];
    }
    return self;
}

- (AVAudioPlayer *)player:(NSString *)name {
    NSURL *url = [NSBundle.mainBundle URLForResource:name withExtension:@"wav" subdirectory:@"GameAssets"];
    if (!url)
        return nil;
    AVAudioPlayer *p = [[AVAudioPlayer alloc] initWithContentsOfURL:url error:nil];
    [p prepareToPlay];
    return p;
}

- (void)effect:(NSString *)name {
    if (_muted || _suspended)
        return;
    NSIndexSet *finished =
        [_voices indexesOfObjectsPassingTest:^BOOL(AVAudioPlayer *p, NSUInteger i, BOOL *stop) {
          return !p.playing;
        }];
    [_voices removeObjectsAtIndexes:finished];
    if (_voices.count >= 6) {
        [_voices[0] stop];
        [_voices removeObjectAtIndex:0];
    }
    AVAudioPlayer *p = [self player:name];
    if (p) {
        [_voices addObject:p];
        [p play];
    }
}

- (void)melody:(NSString *)name {
    if (_muted || _suspended)
        return;
    [_music stop];
    _music = [self player:name];
    [_music play];
}

- (void)warning:(BOOL)active {
    if (!active) {
        [_paused removeObjectIdenticalTo:_warning];
        [_warning stop];
        _warning = nil;
        return;
    }
    if (_muted || _suspended || _warning)
        return;
    _warning = [self player:@"warning"];
    _warning.numberOfLoops = -1;
    [_warning play];
}

- (void)pause {
    if (_suspended)
        return;
    _suspended = YES;
    [_paused removeAllObjects];
    NSMutableArray *all = [_voices mutableCopy];
    if (_music)
        [all addObject:_music];
    if (_warning)
        [all addObject:_warning];
    for (AVAudioPlayer *p in all)
        if (p.playing) {
            [_paused addObject:p];
            [p pause];
        }
}

- (void)resume {
    if (!_suspended)
        return;
    _suspended = NO;
    if (!_muted)
        for (AVAudioPlayer *p in _paused)
            [p play];
    [_paused removeAllObjects];
}

- (void)stop {
    for (AVAudioPlayer *p in _voices)
        [p stop];
    [_voices removeAllObjects];
    [_music stop];
    _music = nil;
    [_warning stop];
    _warning = nil;
    [_paused removeAllObjects];
}

- (void)setMuted:(BOOL)muted {
    _muted = muted;
    if (muted)
        [self stop];
}

@end
