// 금액 입력에 쓰는 계산 ( 입금 , 출금 , 이체에서 함께 쓴다 )

const int maxAmount = 9999999999;       // 한 번에 적을 수 있는 가장 큰 금액 ( 열 자리 )

// 1. 숫자판을 누르면 뒤에 붙인다 : 12 에서 3 을 누르면 123
int push( int amount, String number ) {
  final int next = int.parse( "$amount$number" );
  return next > maxAmount ? amount : next;
}

// 2. 지우기를 누르면 끝 숫자를 뺀다 : 123 → 12
int pop( int amount ) {
  return amount ~/ 10;
}

// 3. 빠른 금액 버튼을 누르면 더한다
int plus( int amount, int more ) {
  final int next = amount + more;
  return next > maxAmount ? amount : next;
}
