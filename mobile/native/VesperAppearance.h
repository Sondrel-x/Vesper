#pragma once
#import <UIKit/UIKit.h>

static inline UIColor *VesperRGB(unsigned int rgb) {
    return [UIColor colorWithRed:((rgb >> 16) & 255)/255.0
                           green:((rgb >> 8) & 255)/255.0
                            blue:(rgb & 255)/255.0 alpha:1];
}
static inline UIColor *VesperPaletteColor(NSUInteger index, unsigned int fallback) {
    NSArray<NSString *> *parts=[[NSUserDefaults.standardUserDefaults stringForKey:@"VesperPalette"] componentsSeparatedByString:@","];
    if (parts.count!=5 || parts[index].length!=7) return VesperRGB(fallback);
    unsigned int value=0;
    return [[NSScanner scannerWithString:[parts[index] substringFromIndex:1]] scanHexInt:&value] ? VesperRGB(value) : VesperRGB(fallback);
}
static inline UIColor *VesperBackground(void) { return VesperPaletteColor(0,0x0F191D); }
static inline UIColor *VesperSurface(void) { return VesperPaletteColor(1,0x1B2D31); }
static inline UIColor *VesperAccent(void) { return VesperPaletteColor(2,0x85E8C4); }
static inline UIColor *VesperInk(void) { return VesperPaletteColor(3,0xF1F7EF); }
static inline UIColor *VesperMuted(void) { return VesperPaletteColor(4,0xB1C4C6); }

static inline void VesperStyleNavigation(UINavigationController *nav) {
    if (!nav) return;
    nav.overrideUserInterfaceStyle = UIUserInterfaceStyleDark;
    nav.view.tintColor = VesperAccent();
    nav.navigationBar.tintColor = VesperAccent();
    nav.toolbar.tintColor = VesperAccent();
    if (@available(iOS 13.0, *)) {
        UINavigationBarAppearance *a = [UINavigationBarAppearance new];
        [a configureWithOpaqueBackground];
        a.backgroundColor = VesperBackground();
        a.titleTextAttributes = @{NSForegroundColorAttributeName:VesperInk()};
        a.largeTitleTextAttributes = a.titleTextAttributes;
        nav.navigationBar.standardAppearance = a;
        nav.navigationBar.scrollEdgeAppearance = a;
        nav.navigationBar.compactAppearance = a;
        UIToolbarAppearance *t = [UIToolbarAppearance new];
        [t configureWithOpaqueBackground];
        t.backgroundColor = VesperSurface();
        nav.toolbar.standardAppearance = t;
        if (@available(iOS 15.0, *)) nav.toolbar.scrollEdgeAppearance = t;
    }
}

static inline UILabel *VesperLabel(NSString *text, CGFloat size, UIFontWeight weight, UIColor *color) {
    UILabel *label = [UILabel new];
    label.text = text;
    label.font = [UIFont systemFontOfSize:size weight:weight];
    label.textColor = color;
    label.numberOfLines = 0;
    return label;
}

static inline UIView *VesperProfileHeader(CGFloat width, id target, SEL action) {
    UIView *header = [[UIView alloc] initWithFrame:CGRectMake(0, 0, MAX(width, 200), 290)];
    header.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    header.backgroundColor = VesperBackground();
    UIView *card = [UIView new];
    card.translatesAutoresizingMaskIntoConstraints = NO;
    card.backgroundColor = VesperSurface();
    card.layer.cornerRadius = 18;
    card.layer.borderColor = VesperRGB(0x405658).CGColor;
    card.layer.borderWidth = 1;
    [header addSubview:card];
    UILabel *brand = VesperLabel(@"VESPER  /  MOBILE", 11, UIFontWeightBold, VesperAccent());
    UILabel *title = VesperLabel(@"Your game. Your way.", 25, UIFontWeightBold, VesperInk());
    UILabel *subtitle = VesperLabel(@"Minecraft Java Edition\nManage profiles, mods and resource packs.", 13, UIFontWeightRegular, VesperMuted());
    UIButton *create = [UIButton buttonWithType:UIButtonTypeSystem];
    [create setTitle:@"+ Create Vesper profile" forState:UIControlStateNormal];
    [create setTitleColor:VesperBackground() forState:UIControlStateNormal];
    create.titleLabel.font = [UIFont systemFontOfSize:15 weight:UIFontWeightSemibold];
    create.backgroundColor = VesperAccent();
    create.layer.cornerRadius = 10;
    [create addTarget:target action:action forControlEvents:UIControlEventTouchUpInside];
    [create.heightAnchor constraintEqualToConstant:44].active = YES;
    UIButton *skin = [UIButton buttonWithType:UIButtonTypeSystem];
    [skin setTitle:@"Change skin" forState:UIControlStateNormal];
    [skin setTitleColor:VesperAccent() forState:UIControlStateNormal];
    [skin addTarget:target action:NSSelectorFromString(@"vesperChangeSkin") forControlEvents:UIControlEventTouchUpInside];
    [skin.heightAnchor constraintEqualToConstant:44].active = YES;
    UILabel *credit = VesperLabel(@"Open source • Amethyst runtime (LGPL-3.0)", 10, UIFontWeightRegular, VesperMuted());
    UIStackView *stack = [[UIStackView alloc] initWithArrangedSubviews:@[brand,title,subtitle,create,skin,credit]];
    stack.axis = UILayoutConstraintAxisVertical;
    stack.spacing = 7;
    stack.translatesAutoresizingMaskIntoConstraints = NO;
    [card addSubview:stack];
    [NSLayoutConstraint activateConstraints:@[
        [card.leadingAnchor constraintEqualToAnchor:header.leadingAnchor constant:16],
        [card.trailingAnchor constraintEqualToAnchor:header.trailingAnchor constant:-16],
        [card.topAnchor constraintEqualToAnchor:header.topAnchor constant:10],
        [card.bottomAnchor constraintEqualToAnchor:header.bottomAnchor constant:-10],
        [stack.leadingAnchor constraintEqualToAnchor:card.leadingAnchor constant:16],
        [stack.trailingAnchor constraintEqualToAnchor:card.trailingAnchor constant:-16],
        [stack.centerYAnchor constraintEqualToAnchor:card.centerYAnchor],
        [stack.topAnchor constraintGreaterThanOrEqualToAnchor:card.topAnchor constant:10],
        [stack.bottomAnchor constraintLessThanOrEqualToAnchor:card.bottomAnchor constant:-10]
    ]];
    return header;
}
