import "package:flutter/services.dart";
import "../data/models.dart";
import "buttons.dart";
import "colors.dart";
import "font.dart";
import "format.dart";
import "icons.dart";
import "ui.dart";

// 입력칸 하나 : 이름 , 네모 칸 , 도움말 또는 오류
class AppField extends StatelessWidget {
  final String label;
  final TextEditingController controller;      // 입력한 글자를 들고 있는 것
  final String help;
  final String error;
  final bool secret;                           // true 이면 * 로 가린다
  final TextInputType keyboard;
  final List<TextInputFormatter> formatters;   // 입력할 수 있는 글자 제한
  final bool next;                             // true 이면 자판에 다음 키가 나오고 , 누르면 아래 칸으로 간다
  final VoidCallback? onChanged;

  const AppField( {
    super.key,
    required this.label,
    required this.controller,
    this.help = "",
    this.error = "",
    this.secret = false,
    this.keyboard = TextInputType.text,
    this.formatters = const [ ],
    this.next = false,
    this.onChanged,
  } );

  @override
  Widget build( BuildContext context ) {
    final bool bad = error.isNotEmpty;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 6,
      children: [
        Text( label, style: font( 13, color: AppColors.sub ) ),
        SizedBox(
          height: 52,
          child: TextField(
            controller: controller,
            obscureText: secret,
            obscuringCharacter: "*",
            keyboardType: keyboard,
            textInputAction: next ? TextInputAction.next : TextInputAction.done,
            inputFormatters: formatters,
            style: font( 16, digit: true ),
            cursorColor: AppColors.pink,
            decoration: InputDecoration(
              filled: true,
              fillColor: AppColors.white,
              contentPadding: const EdgeInsets.symmetric( horizontal: 15, vertical: 14 ),     // 14 + 글자 줄 24 + 14 = 52
              enabledBorder: boxLine( bad ? AppColors.red : AppColors.line, bad ? 1.5 : 1 ),
              focusedBorder: boxLine( bad ? AppColors.red : AppColors.pink, 1.5 ),
            ),
            onChanged: ( value ) { if( onChanged != null ){ onChanged!(); } },
          ),
        ),
        if( help.isNotEmpty && !bad ) Text( help, style: font( 13, color: AppColors.sub ) ),
        if( bad ) errorText( error ),
      ],
    );
  }
}

// 네모 칸의 줄 ( 둥근 모서리 없음 )
OutlineInputBorder boxLine( Color color, double width ) {
  return OutlineInputBorder(
    borderRadius: BorderRadius.zero,
    borderSide: BorderSide( color: color, width: width ),
    gapPadding: 0,       // 글자가 시작하는 자리를 contentPadding 그대로
  );
}

// 여러 줄 입력칸 ( 소명 내용 )
class AppTextArea extends StatelessWidget {
  final TextEditingController controller;
  final int minLines;
  final VoidCallback? onChanged;

  const AppTextArea( { super.key, required this.controller, this.minLines = 3, this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    return TextField(
      controller: controller,
      minLines: minLines,
      maxLines: null,       // 쓰는 만큼 늘어난다
      keyboardType: TextInputType.multiline,
      style: font( 14, line: 1.55 ),
      cursorColor: AppColors.pink,
      decoration: InputDecoration(
        filled: true,
        fillColor: AppColors.white,
        contentPadding: const EdgeInsets.all( 13 ),
        enabledBorder: boxLine( AppColors.line, 1 ),
        focusedBorder: boxLine( AppColors.pink, 1.5 ),
      ),
      onChanged: ( value ) { if( onChanged != null ){ onChanged!(); } },
    );
  }
}

// 생년월일 칸 : 숫자만 눌러도 1990.05.14 모양이 되게
class BirthFormatter extends TextInputFormatter {

  @override
  TextEditingValue formatEditUpdate( TextEditingValue oldValue, TextEditingValue newValue ) {
    // 1. 숫자만 여덟 자리까지 남긴다
    String digits = newValue.text.replaceAll( RegExp( "[^0-9]" ), "" );
    if( digits.length > 8 ){ digits = digits.substring( 0, 8 ); }
    // 2. 네 자리 , 두 자리 , 두 자리 사이에 점을 넣는다
    String text = "";
    for( int i = 0; i < digits.length; i++ ){
      if( i == 4 || i == 6 ){ text += "."; }
      text += digits[i];
    }
    return TextEditingValue( text: text, selection: TextSelection.collapsed( offset: text.length ) );
  }
}

// 네모 체크
class AppCheck extends StatelessWidget {
  final bool on;

  const AppCheck( this.on, { super.key } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      width: 20,
      height: 20,
      alignment: Alignment.center,
      decoration: BoxDecoration(
        color: on ? AppColors.pink : AppColors.white,
        border: Border.all( color: on ? AppColors.pink : AppColors.mute, width: 1.5 ),
      ),
      child: on ? Container( width: 8, height: 8, color: AppColors.white ) : null,
    );
  }
}

// 약관 동의 : 전체 동의 한 줄과 약관 목록
class AgreeList extends StatelessWidget {
  final List<String> items;          // 약관 이름
  final List<bool> values;           // 동의했는지
  final VoidCallback onChanged;      // 값이 바뀌면 화면을 다시 그리게

  const AgreeList( { super.key, required this.items, required this.values, required this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    final bool all = !values.contains( false );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 16,
      children: [
        // 1. 전체 동의 : 모두 같은 값으로
        Tap(
          onTap: () {
            for( int i = 0; i < values.length; i++ ){ values[i] = !all; }
            onChanged();
          },
          child: Container(
            height: 56,
            color: AppColors.soft,
            padding: const EdgeInsets.symmetric( horizontal: 14 ),
            child: Row(
              spacing: 12,
              children: [
                AppCheck( all ),
                Text( "전체 동의", style: font( 16, weight: 600 ) ),
              ],
            ),
          ),
        ),
        // 2. 약관 하나씩 ( 보기 화면은 67화면에 없어서 글자만 둔다 )
        Column(
          children: [
            for( int i = 0; i < items.length; i++ )
              Tap(
                onTap: () {
                  values[i] = !values[i];
                  onChanged();
                },
                child: Container(
                  height: 52,
                  padding: const EdgeInsets.symmetric( horizontal: 14 ),
                  child: Row(
                    spacing: 12,
                    children: [
                      AppCheck( values[i] ),
                      Expanded( child: Text( items[i], style: font( 15 ) ) ),
                      Text( "보기", style: font( 13, color: AppColors.sub ) ),
                    ],
                  ),
                ),
              ),
          ],
        ),
      ],
    );
  }
}

// 사실 확인 체크 한 줄 ( 소명서류 )
class CheckLine extends StatelessWidget {
  final String text;
  final bool on;
  final VoidCallback onTap;

  const CheckLine( { super.key, required this.text, required this.on, required this.onTap } );

  @override
  Widget build( BuildContext context ) {
    return Tap(
      onTap: onTap,
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 10,
        children: [
          AppCheck( on ),
          Expanded( child: AppText( text, style: font( 13, line: 1.5, color: AppColors.text ) ) ),
        ],
      ),
    );
  }
}

// 비밀번호 네모 ( total 자리 중 count 자리를 눌렀음 )
class PinDots extends StatelessWidget {
  final int total;
  final int count;

  const PinDots( { super.key, required this.total, required this.count } );

  @override
  Widget build( BuildContext context ) {
    return Semantics(
      label: "$total자리 중 $count자리 입력",
      child: Row(
        mainAxisAlignment: MainAxisAlignment.center,
        spacing: 16,
        children: [
          for( int i = 0; i < total; i++ )
            Container( width: 14, height: 14, color: i < count ? AppColors.pink : AppColors.line ),
        ],
      ),
    );
  }
}

// 숫자판 ( big : 비밀번호용 큰 숫자판 , left : 왼쪽 아래 글자 , 빈칸이면 없음 )
class Keypad extends StatelessWidget {
  final void Function( String number ) onNumber;
  final VoidCallback onDelete;
  final bool big;
  final String left;

  const Keypad( { super.key, required this.onNumber, required this.onDelete, this.big = false, this.left = "" } );

  @override
  Widget build( BuildContext context ) {
    // 칸 높이 ( 세로가 짧은 휴대폰에서는 낮춘다 )
    double height = big ? 72 : 60;
    if( !big && MediaQuery.sizeOf( context ).height < 700 ){ height = 48; }
    return Padding(
      padding: big ? const EdgeInsets.fromLTRB( 20, 8, 20, 36 ) : const EdgeInsets.symmetric( horizontal: 20 ),
      child: Column(
        spacing: big ? 4 : 2,
        children: [
          numberRow( [ number( "1", height ), number( "2", height ), number( "3", height ) ] ),
          numberRow( [ number( "4", height ), number( "5", height ), number( "6", height ) ] ),
          numberRow( [ number( "7", height ), number( "8", height ), number( "9", height ) ] ),
          numberRow( [ number( left, height ), number( "0", height ), deleteButton( height ) ] ),
        ],
      ),
    );
  }

  // 한 줄에 세 칸
  Widget numberRow( List<Widget> cells ) {
    return Row(
      spacing: big ? 4 : 2,
      children: [ for( final Widget cell in cells ) Expanded( child: cell ) ],
    );
  }

  // 숫자 한 칸
  Widget number( String text, double height ) {
    if( text.isEmpty ){ return SizedBox( height: height ); }
    return Tap(
      onTap: () { onNumber( text ); },
      child: Container(
        height: height,
        alignment: Alignment.center,
        child: Text( text, style: font( big ? 26 : 24, weight: 500 ) ),
      ),
    );
  }

  // 지우기 칸
  Widget deleteButton( double height ) {
    return Tap(
      label: "지우기",
      onTap: onDelete,
      child: Container(
        height: height,
        alignment: Alignment.center,
        child: const AppIcon( "del", size: 24, color: AppColors.sub ),
      ),
    );
  }
}

// 인증번호 여섯 칸 ( 네모는 보여 주기만 하고 , 글자는 위에 겹친 투명한 입력칸이 받는다 )
class OtpInput extends StatelessWidget {
  final TextEditingController controller;
  final VoidCallback onChanged;

  const OtpInput( { super.key, required this.controller, required this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    final String code = controller.text;
    return SizedBox(
      height: 56,
      child: Stack(
        children: [
          // 1. 눈에 보이는 네모 여섯 개
          Row(
            spacing: 8,
            children: [
              for( int i = 0; i < 6; i++ )
                Expanded(
                  child: Container(
                    height: 56,
                    alignment: Alignment.center,
                    decoration: BoxDecoration(
                      border: Border.all( color: i < code.length ? AppColors.pink : AppColors.line, width: i < code.length ? 1.5 : 1 ),
                    ),
                    child: Text( i < code.length ? code[i] : "", style: font( 24, weight: 600 ) ),
                  ),
                ),
            ],
          ),
          // 2. 투명한 입력칸
          Positioned.fill(
            child: TextField(
              controller: controller,
              autofocus: true,
              keyboardType: TextInputType.number,
              inputFormatters: [ FilteringTextInputFormatter.digitsOnly, LengthLimitingTextInputFormatter( 6 ) ],
              showCursor: false,
              enableInteractiveSelection: false,
              style: font( 16, color: const Color( 0x00000000 ) ),
              decoration: const InputDecoration( border: InputBorder.none ),
              onChanged: ( value ) { onChanged(); },
            ),
          ),
        ],
      ),
    );
  }
}

// 금액 자리 : 위 글자 , 큰 금액 , 한글 금액 또는 오류 , 빠른 금액 버튼
class AmountArea extends StatelessWidget {
  final String label;
  final int amount;
  final String error;
  final List<Widget> chips;

  const AmountArea( { super.key, this.label = "", required this.amount, this.error = "", required this.chips } );

  @override
  Widget build( BuildContext context ) {
    final bool bad = error.isNotEmpty;
    return Center(
      child: SingleChildScrollView(
        padding: const EdgeInsets.symmetric( horizontal: 20 ),
        child: Column(
          spacing: 6,
          children: [
            if( label.isNotEmpty ) subText( label ),
            Text( won( amount ), style: font( 36, weight: 700, color: bad ? AppColors.red : AppColors.ink, digit: true ) ),
            if( bad )
              Padding( padding: const EdgeInsets.only( top: 2 ), child: errorText( error ) )
            else
              noteText( amount == 0 ? " " : "${korean( amount )} 원" ),
            Padding(
              padding: const EdgeInsets.only( top: 12 ),
              child: Wrap( alignment: WrapAlignment.center, spacing: 8, runSpacing: 8, children: chips ),       // 자리가 모자라면 다음 줄로
            ),
          ],
        ),
      ),
    );
  }
}

// 빠른 금액 버튼 ( +1만 , 전액 )
class AmountChip extends StatelessWidget {
  final String text;
  final VoidCallback onTap;

  const AmountChip( this.text, { super.key, required this.onTap } );

  @override
  Widget build( BuildContext context ) {
    return Tap(
      onTap: onTap,
      child: Container(
        height: 36,
        padding: const EdgeInsets.symmetric( horizontal: 12 ),
        decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.line ) ),
        child: Center( widthFactor: 1, child: Text( text, style: font( 13, color: AppColors.text ) ) ),
      ),
    );
  }
}

// 통장 고르기 상자 ( 누르면 내 통장 목록이 열린다 )
class AccountBox extends StatelessWidget {
  final String label;
  final Account account;
  final List<Account> accounts;
  final void Function( Account account ) onChanged;

  const AccountBox( { super.key, required this.label, required this.account, required this.accounts, required this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    return PopupMenuButton<Account>(
      tooltip: "",
      color: AppColors.white,
      shape: const RoundedRectangleBorder(),
      position: PopupMenuPosition.under,
      onSelected: onChanged,
      itemBuilder: ( context ) {
        return [
          for( final Account row in accounts )
            PopupMenuItem<Account>( value: row, child: Text( "${row.name} ${row.no}", style: font( 15, digit: true ) ) ),
        ];
      },
      child: Container(
        constraints: const BoxConstraints( minHeight: 64 ),
        padding: const EdgeInsets.symmetric( horizontal: 16 ),
        decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.line2 ) ),
        child: Row(
          children: [
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: 2,
                children: [
                  Text( label, style: font( 12, color: AppColors.sub ) ),
                  Wrap(
                    spacing: 4,
                    children: [
                      Text( account.name, style: font( 15, weight: 600 ) ),
                      Text( account.no, style: font( 15, digit: true ) ),
                    ],
                  ),
                ],
              ),
            ),
            const AppIcon( "down", size: 18, stroke: 2, color: AppColors.sub ),
          ],
        ),
      ),
    );
  }
}

// 하나 고르기 상자 ( 거래 상대와의 관계 )
class SelectBox extends StatelessWidget {
  final String value;              // 고른 값 ( 아직이면 빈칸 )
  final List<String> items;
  final void Function( String item ) onChanged;

  const SelectBox( { super.key, required this.value, required this.items, required this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    return PopupMenuButton<String>(
      tooltip: "",
      color: AppColors.white,
      shape: const RoundedRectangleBorder(),
      position: PopupMenuPosition.under,
      onSelected: onChanged,
      itemBuilder: ( context ) {
        return [
          for( final String item in items )
            PopupMenuItem<String>( value: item, child: Text( item, style: font( 15 ) ) ),
        ];
      },
      child: Container(
        height: 48,
        padding: const EdgeInsets.symmetric( horizontal: 14 ),
        decoration: BoxDecoration( color: AppColors.white, border: Border.all( color: AppColors.line ) ),
        child: Row(
          children: [
            Expanded( child: Text( value.isEmpty ? "골라 주세요" : value, style: font( 15, color: value.isEmpty ? AppColors.off : AppColors.ink ) ) ),
            const AppIcon( "down", size: 18, stroke: 2, color: AppColors.sub ),
          ],
        ),
      ),
    );
  }
}

// 둘 중 하나 고르기 ( 주민등록증 , 운전면허증 )
class SegmentBox extends StatelessWidget {
  final List<String> items;
  final String value;
  final void Function( String item ) onChanged;

  const SegmentBox( { super.key, required this.items, required this.value, required this.onChanged } );

  @override
  Widget build( BuildContext context ) {
    return Container(
      color: AppColors.soft,
      padding: const EdgeInsets.all( 3 ),
      child: Row(
        children: [
          for( final String item in items )
            Expanded(
              child: Tap(
                onTap: () { onChanged( item ); },
                child: Container(
                  height: 40,
                  alignment: Alignment.center,
                  color: item == value ? AppColors.white : AppColors.soft,
                  child: Text( item, style: font( 14, weight: item == value ? 600 : 400, color: item == value ? AppColors.ink : AppColors.sub ) ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}
