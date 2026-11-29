#import <UIKit/UIKit.h>
#import <CoreMotion/CoreMotion.h>
#import <JavaScriptCore/JavaScriptCore.h>
#import <QuartzCore/QuartzCore.h>
#import <TargetConditionals.h>
#import "Renderer.h"
#import "Presentation.h"

@interface SentinelButton : UIButton
@end
@implementation SentinelButton

- (BOOL)accessibilityActivate {
    // Actions fire on press; VoiceOver activation must use that same boundary.
    if (self.allControlEvents & UIControlEventTouchDown) {
        [self sendActionsForControlEvents:UIControlEventTouchDown];
        return YES;
    }
    return [super accessibilityActivate];
}

@end

@interface SentinelController : UIViewController <MTKViewDelegate>
- (void)activate;
- (void)deactivate;
@end
@implementation SentinelController {
    MTKView *_metal;
    SentinelRenderer *_renderer;
    SentinelBackdrop *_backdrop;
    SentinelHUD *_hud;
    SentinelAudio *_audio;
    CMMotionManager *_motion;
    JSContext *_context;
    JSValue *_api;
    NSDictionary *_state;
    NSMutableDictionary *_progress;
    NSString *_screen, *_message;
    UIButton *_absorb, *_transfer, *_pause, *_center, *_map, *_levels;
    NSArray<UIButton *> *_creations;
    SMCalibration _calibration;
    SMQuaternion _sensor, _camera;
    BOOL _motionReady, _calibrating, _paused, _foreground, _failed;
    double _lastTime, _visualTime, _lossSeconds, _accumulator, _messageSeconds;
}

- (BOOL)prefersStatusBarHidden {
    return YES;
}

- (UIInterfaceOrientationMask)supportedInterfaceOrientations {
    return UIInterfaceOrientationMaskLandscape;
}

- (BOOL)prefersHomeIndicatorAutoHidden {
    return YES;
}

- (NSString *)resource:(NSString *)name extension:(NSString *)extension {
    return [NSBundle.mainBundle pathForResource:name ofType:extension inDirectory:@"GameAssets"];
}

- (id)json:(NSString *)name {
    NSData *data = [NSData dataWithContentsOfFile:[self resource:name extension:@"json"]];
    return data ? [NSJSONSerialization JSONObjectWithData:data options:0 error:nil] : nil;
}

- (void)failure:(NSString *)message {
    if (_failed)
        return;
    _failed = YES;
    _paused = YES;
    [_audio stop];
    UIAlertController *alert = [UIAlertController alertControllerWithTitle:@"Unable to run The Sentinel"
                                                                   message:message
                                                            preferredStyle:UIAlertControllerStyleAlert];
    [alert addAction:[UIAlertAction actionWithTitle:@"OK" style:UIAlertActionStyleDefault handler:nil]];
    dispatch_async(dispatch_get_main_queue(), ^{
      [self presentViewController:alert animated:YES completion:nil];
    });
}

- (void)viewDidLoad {
    [super viewDidLoad];
    _screen = @"welcome";
    _message = @"";
    _state = @{};
    _foreground = YES;
    _sensor = SMIdentity();
    _camera = SMView(0, -.12, 0);
    _progress = [[[NSUserDefaults standardUserDefaults] dictionaryForKey:@"sentinel.levels"] mutableCopy]
                    ?: [NSMutableDictionary dictionary];
    if (!_progress[@"0"])
        _progress[@"0"] = @"";
    self.view.backgroundColor = UIColor.blackColor;
    _backdrop = [SentinelBackdrop new];
    _backdrop.screen = _screen;
    _backdrop.mountains = [self json:@"mountains"];
    [self.view addSubview:_backdrop];
    id<MTLDevice> device = MTLCreateSystemDefaultDevice();
    if (!device) {
        [self failure:@"This device does not support Metal."];
        return;
    }
    NSArray *meshes = [self json:@"meshes"];
    if (meshes.count != 7) {
        [self failure:@"Missing model resources. Run make prepare before building in Xcode."];
        return;
    }
    _metal = [[MTKView alloc] initWithFrame:self.view.bounds device:device];
    _metal.preferredFramesPerSecond = 60;
    NSError *error = nil;
    _renderer = [[SentinelRenderer alloc] initWithView:_metal meshes:meshes error:&error];
    if (!_renderer) {
        [self failure:error.localizedDescription];
        return;
    }
    [self.view addSubview:_metal];
    _hud = [SentinelHUD new];
    [self.view addSubview:_hud];
    _audio = [SentinelAudio new];
    _audio.muted = [[NSUserDefaults standardUserDefaults] boolForKey:@"sentinel.muted"];
    _context = [JSContext new];
    __weak SentinelController *weakSelf = self;
    _context.exceptionHandler = ^(JSContext *context, JSValue *exception) {
      [weakSelf failure:[exception toString]];
    };
    _context[@"window"] = _context.globalObject;
    for (NSString *name in @[ @"world", @"game", @"Bridge" ]) {
        NSString *path = [self resource:name extension:@"js"];
        NSString *source =
            path ? [NSString stringWithContentsOfFile:path encoding:NSUTF8StringEncoding error:nil] : nil;
        if (!source) {
            [self failure:[@"Missing game resource: " stringByAppendingString:name]];
            return;
        }
        [_context evaluateScript:source withSourceURL:[NSURL fileURLWithPath:path]];
        if (_failed)
            return;
    }
    _api = _context[@"Sentinel"][@"Native"];
    [_api invokeMethod:@"configure" withArguments:@[ meshes ]];
    _absorb = [self button:@"ABSORB" symbol:nil selector:@selector(action:)];
    _absorb.accessibilityIdentifier = @"absorb";
    _transfer = [self button:@"TRANSFER" symbol:nil selector:@selector(action:)];
    _transfer.accessibilityIdentifier = @"transfer";
    NSMutableArray *creations = [NSMutableArray array];
    NSArray *commands = @[ @"tree", @"boulder", @"robot", @"hyperspace" ],
            *symbols = @[ @"tree.fill", @"cube.fill", @"figure.stand", @"sparkles" ], *labels = @[
                @"Create tree (1 energy)", @"Create boulder (2 energy)", @"Create robot (3 energy)",
                @"Hyperspace (3 energy)"
            ];
    for (int i = 0; i < 4; i++) {
        UIButton *b = [self button:labels[i] symbol:symbols[i] selector:@selector(action:)];
        b.accessibilityIdentifier = commands[i];
        [creations addObject:b];
    }
    _creations = creations;
    _pause = [self button:@"PAUSE" symbol:nil selector:@selector(pausePressed)];
    _center = [self button:@"CENTER" symbol:nil selector:@selector(centerPressed)];
    _map = [self button:@"MAP" symbol:nil selector:@selector(mapPressed)];
    _levels = [self button:@"LEVELS" symbol:nil selector:@selector(levelsPressed)];
    [_metal addGestureRecognizer:[[UITapGestureRecognizer alloc] initWithTarget:self
                                                                         action:@selector(primary)]];
#if TARGET_OS_SIMULATOR
    [_metal addGestureRecognizer:[[UIPanGestureRecognizer alloc] initWithTarget:self
                                                                         action:@selector(simulatorLook:)]];
#endif
    _motion = [CMMotionManager new];
    _motion.deviceMotionUpdateInterval = .01;
    NSNotificationCenter *notifications = NSNotificationCenter.defaultCenter;
    [notifications addObserver:self
                      selector:@selector(interrupted:)
                          name:AVAudioSessionInterruptionNotification
                        object:nil];
    NSString *saved = [[NSUserDefaults standardUserDefaults] stringForKey:@"sentinel.session"];
    if (saved.length) {
        @try {
            NSDictionary *world = [[_api invokeMethod:@"restore" withArguments:@[ saved ]] toDictionary];
            if (world) {
                [_renderer setWorld:world];
                _screen = @"playing";
                _paused = YES;
                NSArray *q = [[NSUserDefaults standardUserDefaults] arrayForKey:@"sentinel.camera"];
                if (q.count == 4)
                    _camera = SMNormalize((SMQuaternion){
                        [q[0] doubleValue], [q[1] doubleValue], [q[2] doubleValue], [q[3] doubleValue]});
            }
        } @catch (NSException *exception) {
            [[NSUserDefaults standardUserDefaults] removeObjectForKey:@"sentinel.session"];
            _screen = @"welcome";
        }
    }
    [self activate];
    _metal.delegate = self;
}

- (UIButton *)button:(NSString *)label symbol:(NSString *)symbol selector:(SEL)selector {
    UIButton *b = [[SentinelButton alloc] initWithFrame:CGRectZero];
    b.accessibilityLabel = label;
    if (symbol) {
        [b setImage:[UIImage systemImageNamed:symbol] forState:UIControlStateNormal];
        [b setPreferredSymbolConfiguration:[UIImageSymbolConfiguration
                                               configurationWithPointSize:28
                                                                   weight:UIImageSymbolWeightMedium]
                           forImageInState:UIControlStateNormal];
    } else {
        [b setTitle:label forState:UIControlStateNormal];
        b.titleLabel.font = [UIFont monospacedSystemFontOfSize:12 weight:UIFontWeightSemibold];
    }
    b.tintColor = [UIColor colorWithRed:.55 green:.87 blue:.87 alpha:1];
    [b setTitleColor:b.tintColor forState:UIControlStateNormal];
    b.backgroundColor = [UIColor colorWithRed:.06 green:.12 blue:.16 alpha:.88];
    b.layer.borderColor = [UIColor colorWithRed:.29 green:.49 blue:.53 alpha:1].CGColor;
    b.layer.borderWidth = 1;
    b.layer.cornerRadius = 5;
    [b addTarget:self
                  action:selector
        forControlEvents:selector == @selector(action:) ? UIControlEventTouchDown
                                                        : UIControlEventTouchUpInside];
    [self.view addSubview:b];
    return b;
}

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    CGRect bounds = self.view.bounds;
    CGFloat w = bounds.size.width, h = bounds.size.height;
    _backdrop.frame = _metal.frame = _hud.frame = bounds;
    UIEdgeInsets safe = self.view.safeAreaInsets;
    _absorb.frame = CGRectMake(safe.left + 8, h - safe.bottom - 56, 112, 48);
    _transfer.frame = CGRectMake(safe.left + 8, safe.top + 40, 112, 48);
    for (int i = 0; i < 4; i++)
        _creations[i].frame = CGRectMake(w - safe.right - 64, (h - 248) / 2 + i * 64, 56, 56);
    _pause.frame = CGRectMake(w / 2 - 114, safe.top + 36, 76, 40);
    _center.frame = CGRectMake(w / 2 - 36, safe.top + 36, 76, 40);
    _map.frame = CGRectMake(w / 2 + 42, safe.top + 36, 76, 40);
    _levels.frame = CGRectMake(w / 2 - 45, safe.top + 36, 90, 40);
    [_backdrop setNeedsDisplay];
    [_hud setNeedsDisplay];
}

- (void)activate {
    if (_failed)
        return;
    _foreground = YES;
    _lastTime = 0;
    _metal.paused = NO;
    _motionReady = NO;
    if (_motion.deviceMotionAvailable)
        [_motion startDeviceMotionUpdatesUsingReferenceFrame:CMAttitudeReferenceFrameXArbitraryZVertical];
#if TARGET_OS_SIMULATOR
    _sensor = SMAxis(1, 0, 0, SMTau / 4);
    _motionReady = YES;
#endif
}

- (void)save {
    NSUserDefaults *defaults = NSUserDefaults.standardUserDefaults;
    if ([_screen isEqual:@"playing"] || [_screen isEqual:@"overview"]) {
        NSString *saved = [[_api invokeMethod:@"save" withArguments:@[]] toString];
        [defaults setObject:saved forKey:@"sentinel.session"];
        [defaults setObject:@[ @(_camera.x), @(_camera.y), @(_camera.z), @(_camera.w) ]
                     forKey:@"sentinel.camera"];
    } else
        [defaults removeObjectForKey:@"sentinel.session"];
    [defaults setObject:_progress forKey:@"sentinel.levels"];
    [defaults setBool:_audio.muted forKey:@"sentinel.muted"];
}

- (void)deactivate {
    _foreground = NO;
    _metal.paused = YES;
    [_motion stopDeviceMotionUpdates];
    if ([_screen isEqual:@"playing"] || [_screen isEqual:@"overview"])
        _paused = YES;
    SMResetSteady(&_calibration);
    [_audio pause];
    [self save];
}

- (void)interrupted:(NSNotification *)notification {
    dispatch_async(dispatch_get_main_queue(), ^{
      if ([notification.userInfo[AVAudioSessionInterruptionTypeKey] unsignedIntegerValue] ==
          AVAudioSessionInterruptionTypeBegan)
          [self deactivate];
      else if (self.view.window.windowScene.activationState == UISceneActivationStateForegroundActive)
          [self activate];
    });
}

- (void)sampleMotion {
    CMDeviceMotion *sample = _motion.deviceMotion;
    if (!sample)
        return;
    CMRotationMatrix r = sample.attitude.rotationMatrix;
    const double matrix[9] = {r.m11, r.m12, r.m13, r.m21, r.m22, r.m23, r.m31, r.m32, r.m33};
    // Convert reference-to-device coordinates, then align the landscape screen axes.
    UIInterfaceOrientation orientation = self.view.window.windowScene.interfaceOrientation;
    _sensor = SMCoreMotionToScreen(matrix, orientation == UIInterfaceOrientationLandscapeRight);
    _motionReady = YES;
}

- (void)preview:(NSInteger)number {
    [_audio stop];
    [_audio resume];
    _calibrating = NO;
    _paused = NO;
    _accumulator = 0;
    _visualTime = 0;
    NSDictionary *world = [[_api invokeMethod:@"preview" withArguments:@[ @(number) ]] toDictionary];
    [_renderer setWorld:world];
    _screen = @"preview";
    _message = @"";
    _messageSeconds = 0;
    [self save];
}

- (void)primary {
    if (_failed)
        return;
    if ([_screen isEqual:@"welcome"]) {
        NSInteger highest = 0;
        for (NSString *key in _progress)
            highest = MAX(highest, key.integerValue);
        [self preview:highest];
        [_audio melody:@"intro"];
    } else if ([_screen isEqual:@"preview"]) {
        if (!_calibrating) {
            _calibrating = YES;
            SMResetSteady(&_calibration);
        }
    } else if ([_screen isEqual:@"lost"])
        [self preview:[_state[@"number"] integerValue]];
    else if (_paused)
        [self resume];
}

- (void)resume {
    [self sampleMotion];
    if (!_motionReady) {
        _message = @"WAITING FOR MOTION SENSOR";
        _messageSeconds = 3;
        return;
    }
    SMAlign(&_calibration, _sensor, _camera);
    _paused = NO;
    _screen = @"playing";
    _accumulator = 0;
    _lastTime = 0;
    [_audio resume];
}

- (void)centerPressed {
    if (![_screen isEqual:@"playing"] || _paused)
        return;
    _camera = SMView(SMHeading(_camera, [_state[@"player"][@"headingTurns"] doubleValue]), -.12, 0);
    SMAlign(&_calibration, _sensor, _camera);
}

- (void)mapPressed {
    if ([_screen isEqual:@"overview"])
        [self resume];
    else if ([_screen isEqual:@"playing"]) {
        _screen = @"overview";
        _paused = NO;
        _accumulator = 0;
        [_audio pause];
    }
}

- (void)action:(UIButton *)button {
    if (![_screen isEqual:@"playing"] || _paused || !_foreground)
        return;
    BOOL transfer = [button.accessibilityIdentifier isEqual:@"transfer"];
    NSDictionary *previous = transfer ? [[_api invokeMethod:@"state"
                                              withArguments:@[ NSNull.null ]] toDictionary][@"player"] : nil;
    SMVector forward = SMRotate(_camera, (SMVector){0, 0, -1});
    [_api invokeMethod:@"heading" withArguments:@[ @(SMHeading(_camera, 0)) ]];
    BOOL accepted = [[_api
         invokeMethod:@"action"
        withArguments:@[ button.accessibilityIdentifier, @[ @(forward.x), @(forward.y), @(forward.z) ] ]]
        toBool];
    if (transfer && accepted) {
        NSDictionary *destination = [[_api invokeMethod:@"state"
                                          withArguments:@[ NSNull.null ]] toDictionary][@"player"];
        SMVector from = {[destination[@"x"] doubleValue] + .5,
                         [destination[@"elevation"] doubleValue],
                         -[destination[@"y"] doubleValue] - .5};
        SMVector target = {[previous[@"x"] doubleValue] + .5,
                           [previous[@"elevation"] doubleValue],
                           -[previous[@"y"] doubleValue] - .5};
        _camera = SMLookingAt(from, target, [destination[@"headingTurns"] doubleValue]);
        [self sampleMotion];
        SMAlign(&_calibration, _sensor, _camera);
    }
    [_api invokeMethod:@"heading" withArguments:@[ @(SMHeading(_camera, 0)) ]];
    [self processEvents];
}

- (void)pausePressed {
    if (_paused) {
        [self resume];
        return;
    }
    _paused = YES;
    [_audio pause];
    [self save];
    UIAlertController *menu = [UIAlertController alertControllerWithTitle:@"Paused"
                                                                  message:nil
                                                           preferredStyle:UIAlertControllerStyleAlert];
    __weak SentinelController *weakSelf = self;
    [menu addAction:[UIAlertAction actionWithTitle:@"Resume"
                                             style:UIAlertActionStyleDefault
                                           handler:^(UIAlertAction *a) {
                                             [weakSelf resume];
                                           }]];
    [menu addAction:[UIAlertAction actionWithTitle:@"Restart landscape"
                                             style:UIAlertActionStyleDefault
                                           handler:^(UIAlertAction *a) {
                                             SentinelController *s = weakSelf;
                                             if (s)
                                                 [s preview:[s->_state[@"number"] integerValue]];
                                           }]];
    [menu addAction:[UIAlertAction actionWithTitle:@"Return to title"
                                             style:UIAlertActionStyleDefault
                                           handler:^(UIAlertAction *a) {
                                             SentinelController *s = weakSelf;
                                             if (!s)
                                                 return;
                                             s->_screen = @"welcome";
                                             s->_paused = NO;
                                             s->_visualTime = 0;
                                             s->_calibrating = NO;
                                             [s->_audio stop];
                                             [s save];
                                           }]];
    [menu addAction:[UIAlertAction actionWithTitle:_audio.muted ? @"Enable sound" : @"Mute sound"
                                             style:UIAlertActionStyleDefault
                                           handler:^(UIAlertAction *a) {
                                             SentinelController *s = weakSelf;
                                             if (!s)
                                                 return;
                                             s->_audio.muted = !s->_audio.muted;
                                             [s resume];
                                             [s save];
                                           }]];
    [self presentViewController:menu animated:YES completion:nil];
}

- (void)levelsPressed {
    if (![_screen isEqual:@"preview"])
        return;
    UIAlertController *menu = [UIAlertController alertControllerWithTitle:@"Known landscapes"
                                                                  message:nil
                                                           preferredStyle:UIAlertControllerStyleAlert];
    NSArray *keys =
        [_progress.allKeys sortedArrayUsingComparator:^NSComparisonResult(NSString *a, NSString *b) {
          return [@([a intValue]) compare:@([b intValue])];
        }];
    __weak SentinelController *weakSelf = self;
    for (NSString *key in keys) {
        NSString *result = _progress[key], *marker = [result isEqual:@"won"]    ? @" ✓"
                                                     : [result isEqual:@"lost"] ? @" ✗"
                                                                                : @"";
        [menu addAction:[UIAlertAction
                            actionWithTitle:[NSString stringWithFormat:@"%04d%@", key.intValue, marker]
                                      style:UIAlertActionStyleDefault
                                    handler:^(UIAlertAction *a) {
                                      [weakSelf preview:key.integerValue];
                                    }]];
    }
    [menu addAction:[UIAlertAction actionWithTitle:@"Reset saved progress"
                                             style:UIAlertActionStyleDestructive
                                           handler:^(UIAlertAction *a) {
                                             SentinelController *s = weakSelf;
                                             if (!s)
                                                 return;
                                             s->_progress = [@{@"0" : @""} mutableCopy];
                                             [s save];
                                             [s preview:0];
                                           }]];
    [menu addAction:[UIAlertAction actionWithTitle:@"Cancel" style:UIAlertActionStyleCancel handler:nil]];
    [self presentViewController:menu animated:YES completion:nil];
}

- (void)processEvents {
    NSArray *events = [[_api invokeMethod:@"events" withArguments:@[]] toArray];
    BOOL terminal = NO;
    for (NSDictionary *e in events)
        if ([@[ @"win", @"loss" ] containsObject:e[@"type"]])
            terminal = YES;
    NSDictionary *effects = @{
        @"create" : @"action_success",
        @"absorb" : @"action_success",
        @"error" : @"invalid_action",
        @"drain" : @"energy_drain",
        @"sentryTurn" : @"sentry_rotation",
        @"meanieTurn" : @"meanie_rotation",
        @"meanie" : @"warning"
    };
    for (NSDictionary *event in events) {
        NSString *type = event[@"type"];
        if (effects[type])
            [_audio effect:effects[type]];
        if ([type isEqual:@"transfer"] || [type isEqual:@"hyperspace"]) {
            if (!terminal)
                [_audio melody:@"transfer"];
        }
        if ([type isEqual:@"message"] || [type isEqual:@"error"]) {
            _message = event[@"message"];
            _messageSeconds = [type isEqual:@"message"] ? 6.5 : 2.8;
        }
        if ([type isEqual:@"meanie"]) {
            _message = @"A TREE HAS BECOME A MEANIE";
            _messageSeconds = 2.8;
        }
        if ([type isEqual:@"loss"]) {
            _progress [[_state [@"number"] stringValue]] = @"lost";
            _screen = @"lost";
            _lossSeconds = 0;
            _message = @"";
            [_audio stop];
            [_audio melody:@"loss"];
            [self save];
        }
        if ([type isEqual:@"win"]) {
            _progress [[_state [@"number"] stringValue]] = @"won";
            NSString *key = [event[@"number"] stringValue];
            if (!_progress[key])
                _progress[key] = @"";
            [self preview:[event[@"number"] integerValue]];
            [_audio melody:@"victory"];
            [self save];
        }
    }
}

- (void)drawInMTKView:(MTKView *)view {
    if (_failed)
        return;
    double now = CACurrentMediaTime(), dt = _lastTime ? MIN(.25, now - _lastTime) : 0;
    _lastTime = now;
    [self sampleMotion];
    if (_foreground && !_paused) {
        _visualTime += dt;
        _lossSeconds += dt;
        _messageSeconds = MAX(0, _messageSeconds - dt);
        if (_calibrating && _motionReady && SMSettled(&_calibration, _sensor, dt)) {
            _calibrating = NO;
            [_api invokeMethod:@"start" withArguments:@[]];
            NSDictionary *state = [[_api invokeMethod:@"state"
                                        withArguments:@[ [NSNull null] ]] toDictionary];
            _camera = SMView([state[@"player"][@"headingTurns"] doubleValue], -.12, 0);
            SMAlign(&_calibration, _sensor, _camera);
            _screen = @"playing";
            _accumulator = 0;
            dt = 0;
            [_audio resume];
        }
        if ([_screen isEqual:@"playing"]) {
            _camera = SMCamera(&_calibration, _sensor);
            [_api invokeMethod:@"heading"
                 withArguments:@[ @(SMHeading(_camera, [_state[@"player"][@"headingTurns"] doubleValue])) ]];
            _accumulator += dt;
            double step = 21845. / 1193182;
            int count = floor(_accumulator / step);
            _accumulator -= count * step;
            if (count)
                [_api invokeMethod:@"tick" withArguments:@[ @(count) ]];
            [self processEvents];
        }
    }
    SMVector forward = SMRotate(_camera, (SMVector){0, 0, -1});
    if (![_screen isEqual:@"welcome"]) {
        id direction =
            [_screen isEqual:@"playing"] ? @[ @(forward.x), @(forward.y), @(forward.z) ] : [NSNull null];
        _state = [[_api invokeMethod:@"state" withArguments:@[ direction ]] toDictionary];
    }
    if (!_paused && _foreground && ![_screen isEqual:@"overview"])
        [_audio warning:[_screen isEqual:@"playing"] && [_state[@"warning"] doubleValue] > 0];
    [_renderer drawState:_state screen:_screen camera:_camera time:_visualTime inView:view];
    _backdrop.screen = _screen;
    [_backdrop setNeedsDisplay];
    _hud.screen = _screen;
    _hud.state = _state;
    _hud.message = _messageSeconds > 0 ? _message : @"";
    _hud.calibrating = _calibrating;
    _hud.motionReady = _motionReady;
    _hud.paused = _paused;
    _hud.lossSeconds = _lossSeconds;
    [_hud setNeedsDisplay];
    BOOL playing = [_screen isEqual:@"playing"], overview = [_screen isEqual:@"overview"];
    _absorb.hidden = _transfer.hidden = !playing || _paused;
    for (UIButton *b in _creations)
        b.hidden = !playing || _paused;
    _pause.hidden = !(playing || overview);
    [_pause setTitle:_paused ? @"RESUME" : @"PAUSE" forState:UIControlStateNormal];
    _center.hidden = !playing || _paused;
    _map.hidden = !(playing || overview);
    _levels.hidden = ![_screen isEqual:@"preview"];
}

- (void)mtkView:(MTKView *)view drawableSizeWillChange:(CGSize)size {
}
#if TARGET_OS_SIMULATOR
- (void)simulatorLook:(UIPanGestureRecognizer *)gesture {
    if (![_screen isEqual:@"playing"] || _paused)
        return;
    CGPoint delta = [gesture translationInView:_metal];
    [gesture setTranslation:CGPointZero inView:_metal];
    _camera = SMNormalize(
        SMMultiply(SMMultiply(SMAxis(0, 1, 0, -delta.x * .004), _camera), SMAxis(1, 0, 0, -delta.y * .004)));
    SMAlign(&_calibration, _sensor, _camera);
}
#endif
- (void)dealloc {
    [_motion stopDeviceMotionUpdates];
    [NSNotificationCenter.defaultCenter removeObserver:self];
}

@end
@interface SentinelScene : UIResponder <UIWindowSceneDelegate>
@property(nonatomic, strong) UIWindow *window;
@end
@implementation SentinelScene

- (void)scene:(UIScene *)scene
    willConnectToSession:(UISceneSession *)session
                 options:(UISceneConnectionOptions *)options {
    if (![scene isKindOfClass:UIWindowScene.class])
        return;
    self.window = [[UIWindow alloc] initWithWindowScene:(UIWindowScene *)scene];
    self.window.rootViewController = [SentinelController new];
    [self.window makeKeyAndVisible];
}

- (void)sceneDidBecomeActive:(UIScene *)scene {
    [(SentinelController *)self.window.rootViewController activate];
}

- (void)sceneWillResignActive:(UIScene *)scene {
    [(SentinelController *)self.window.rootViewController deactivate];
}

@end
@interface SentinelApp : UIResponder <UIApplicationDelegate>
@end
@implementation SentinelApp

- (BOOL)application:(UIApplication *)application didFinishLaunchingWithOptions:(NSDictionary *)options {
    return YES;
}

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass(SentinelApp.class));
    }
}
