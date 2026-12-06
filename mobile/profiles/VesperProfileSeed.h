#import <Foundation/Foundation.h>

static BOOL VesperSeed(NSString *game, NSError **error) {
    if (![game.pathComponents containsObject:@"vesper-profiles"]) return YES;
    NSString *source=[NSBundle.mainBundle.resourcePath stringByAppendingPathComponent:@"vesper"];
    NSFileManager *fm=NSFileManager.defaultManager;
    for (NSString *name in [fm enumeratorAtPath:source]) {
        if ([name hasPrefix:@"versions/"]) continue;
        NSString *src=[source stringByAppendingPathComponent:name];
        NSString *dest=[game stringByAppendingPathComponent:name];
        BOOL directory=NO;
        [fm fileExistsAtPath:src isDirectory:&directory];
        BOOL managed = [@[@"mods/sonder-hud.jar", @"mods/vesper-mobile-menu.jar", @"vesper-library/catalog.properties", @"vesper-library/dependencies.properties"] containsObject:name];
        if (directory || ([fm fileExistsAtPath:dest] && (!managed || [fm contentsEqualAtPath:src andPath:dest])) || [fm fileExistsAtPath:[dest stringByAppendingString:@".disabled"]] ||
            [fm fileExistsAtPath:[dest stringByAppendingString:@".removed"]]) continue;
        if (![fm createDirectoryAtPath:dest.stringByDeletingLastPathComponent withIntermediateDirectories:YES attributes:nil error:error]) return NO;
        NSData *data=[NSData dataWithContentsOfFile:src options:NSDataReadingMappedIfSafe error:error];
        if (!data || ![data writeToFile:dest options:NSDataWritingAtomic error:error]) return NO;
    }
    return YES;
}
