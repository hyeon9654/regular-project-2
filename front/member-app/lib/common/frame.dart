import "package:flutter/services.dart";
import "../data/session.dart";
import "../screens/home/notification_list.dart";
import "../screens/me/my_info.dart";
import "buttons.dart";
import "colors.dart";
import "font.dart";
import "go.dart";
import "icons.dart";
import "ui.dart";

// 화면 한 장의 틀 : 위 머리 , 가운데 내용 , 아래 버튼 , 맨 아래 메뉴
class AppScreen extends StatelessWidget {
  final Widget? header;
  final Widget body;
  final Widget? footer;
  final Widget? menu;
  final bool soft;       // true 이면 연한 분홍 바탕

  const AppScreen( { super.key, this.header, required this.body, this.footer, this.menu, this.soft = false } );

  @override
  Widget build( BuildContext context ) {
    // 휴대폰 맨 위 시계와 배터리 , 맨 아래 버튼 줄 : 화면 바탕색 위에 어두운 그림으로
    final Color bottomColor = ( soft && menu == null ) ? AppColors.soft : AppColors.white;
    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: SystemUiOverlayStyle(
        statusBarColor: const Color( 0x00000000 ),       // 투명
        statusBarIconBrightness: Brightness.dark,
        statusBarBrightness: Brightness.light,
        systemNavigationBarColor: bottomColor,                // 안드로이드 14 까지
        systemNavigationBarIconBrightness: Brightness.dark,
        systemNavigationBarContrastEnforced: false,          // 안드로이드 15 부터 : 시스템이 덮는 반투명 막을 끄고 화면 바탕이 보이게
      ),
      child: Scaffold(
        backgroundColor: soft ? AppColors.soft : AppColors.white,
        // SafeArea : 휴대폰 맨 위와 아래의 가려지는 자리를 피한다
        body: SafeArea(
          bottom: menu == null,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if( header != null ) header!,
              Expanded( child: body ),
              if( footer != null ) footer!,
              if( menu != null ) menu!,
            ],
          ),
        ),
      ),
    );
  }
}

// 위 머리 : 뒤로 버튼 , 제목 , 오른쪽 글자 ( 1 / 7 , D-7 )
class AppHeader extends StatelessWidget {
  final String title;
  final String step;
  final bool due;        // true 이면 기한이라 주황 굵은 글자

  const AppHeader( this.title, { super.key, this.step = "", this.due = false } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      height: 56,
      padding: const EdgeInsets.fromLTRB( 8, 0, 20, 0 ),
      child: Row(
        children: [
          Tap(
            label: "뒤로",
            onTap: () { Navigator.maybePop( context ); },
            child: const SizedBox( width: 44, height: 44, child: Center( child: AppIcon( "back", stroke: 2 ) ) ),
          ),
          const SizedBox( width: 4 ),
          Expanded( child: Text( title, style: font( 18, weight: 600 ), maxLines: 1 ) ),
          if( step.isNotEmpty )
            Text( step, style: font( 13, weight: due ? 600 : 400, color: due ? AppColors.orange : AppColors.sub ) ),
        ],
      ),
    );
  }
}

// 홈 머리 : 로고 , 로그아웃 , 알림
class HomeHeader extends StatelessWidget {
  const HomeHeader( { super.key } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      height: 56,
      padding: const EdgeInsets.fromLTRB( 20, 0, 12, 0 ),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        children: [
          Image.asset( "assets/images/fink-logo.png", height: 24, semanticLabel: "Fink!" ),
          Row(
            children: [
              // 내 정보 : 이메일 · 주소 보기와 바꾸기
              Tap(
                onTap: () { Go.to( context, const MyInfoScreen() ); },
                child: Container(
                  height: 44,
                  padding: const EdgeInsets.symmetric( horizontal: 8 ),
                  alignment: Alignment.center,
                  child: Text( "내 정보", style: font( 14, color: AppColors.sub ) ),
                ),
              ),
              // 로그아웃 : 누르면 첫 화면( M1 )으로 ( 원본 화면에는 없어서 더했다 , 손가락으로 누르기 쉽게 높이 44 )
              Tap(
                onTap: () { Go.logout( context ); },
                child: Container(
                  height: 44,
                  padding: const EdgeInsets.symmetric( horizontal: 8 ),
                  alignment: Alignment.center,
                  child: Text( "로그아웃", style: font( 14, color: AppColors.sub ) ),
                ),
              ),
              Tap(
                label: "알림",
                onTap: () { Go.to(context, const NotificationListScreen()); },
                child: const SizedBox(
                  width: 44,
                  height: 44,
                  child: Center(child: AppIcon("bell")),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }
}

// 가운데 내용 : 위에서 아래로 놓고 넘치면 밀어서 본다
class AppBody extends StatelessWidget {
  final EdgeInsets padding;
  final double gap;
  final List<Widget> children;

  // 흰 바탕 화면
  const AppBody( { super.key, this.padding = const EdgeInsets.fromLTRB( 20, 12, 20, 0 ), this.gap = 16, required this.children } );

  // 연한 바탕 화면
  const AppBody.soft( { super.key, required this.children } )
      : padding = const EdgeInsets.fromLTRB( 20, 4, 20, 16 ),
        gap = 14;

  @override
  Widget build( BuildContext context ) {
    return SingleChildScrollView(
      padding: padding,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: gap,
        children: children,
      ),
    );
  }
}

// 아래 버튼 자리
class AppFooter extends StatelessWidget {
  final List<Widget> children;
  final double top;

  const AppFooter( { super.key, required this.children, this.top = 12 } );

  @override
  Widget build( BuildContext context ) {
    return Padding(
      padding: EdgeInsets.fromLTRB( 20, top, 20, 28 ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        spacing: 10,
        children: children,
      ),
    );
  }
}

// 맨 아래 메뉴 : 홈 , 거래내역 , 이체 , 마이
class BottomMenu extends StatelessWidget {
  final String on;       // 지금 화면 ( home list swap profile )

  const BottomMenu( { super.key, this.on = "" } );

  @override
  Widget build( BuildContext context ) {
    // 휴대폰 아래 가려지는 자리만큼 더 높게
    final double bottom = MediaQuery.paddingOf( context ).bottom;
    return Container(
      height: 72 + bottom,
      padding: EdgeInsets.only( bottom: bottom ),
      decoration: const BoxDecoration(
        color: AppColors.white,
        border: Border( top: BorderSide( color: AppColors.line2 ) ),
      ),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          menuItem( "home", "홈", () { Go.home( context ); } ),
          menuItem( "list", "거래내역", () { Go.deals( context ); } ),
          menuItem( "swap", Session.frozen ? "이체 제한" : "이체", () { Go.transfer( context ); } ),
          menuItem( "profile", "마이", () { Go.papers( context ); } ),
        ],
      ),
    );
  }

  // 메뉴 하나
  Widget menuItem( String name, String text, VoidCallback onTap ) {
    // 1. 지금 화면이면 분홍 , 동결이라 막힌 이체는 연한 글자
    Color color = AppColors.sub;
    if( name == "swap" && Session.frozen ){ color = AppColors.mute; }
    if( name == on ){ color = AppColors.pink; }
    // 2. 그림과 글자
    return Expanded(
      child: Tap(
        onTap: name == on ? () { } : onTap,       // 지금 화면이면 움직이지 않는다
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          spacing: 4,
          children: [
            AppIcon( name, color: color ),
            Text( text, style: font( 12, weight: name == on ? 600 : 400, color: color ) ),
          ],
        ),
      ),
    );
  }
}
