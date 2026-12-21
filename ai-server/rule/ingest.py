import re

from langchain_text_splitters import RecursiveCharacterTextSplitter

# 긴 글을 자르는 도구
splitter = RecursiveCharacterTextSplitter(
    chunk_size=250,                # 한 조각은 250자까지
    chunk_overlap=25,              # 앞 조각의 끝부분을 25자까지 겹치기
    separators=["\n", " ", ""],    # 줄바꿈에서 먼저 자르고, 안 되면 빈칸에서
)

# 1) 법령 파일 읽기
def read_doc(file_name):
    # 파일 열기
    file = open("rule/law/" + file_name, encoding="utf-8")
    # 글을 읽어서 한 줄씩 나누기
    lines = file.read().split("\n")
    # 파일 닫기
    file.close()
    # 줄 목록 돌려주기
    return lines


# 2) 조항별로 나누기
def split_article(lines):
    # 조항을 담을 빈 목록
    articles = []
    # 앞의 3줄(이름, 시행일, 주소)은 빼고 한 줄씩 보기
    for line in lines[3:]:
        # "제1조"처럼 시작하는 줄이면 새 조항
        if re.match("제[0-9]+조", line):
            # 여는 괄호 앞 = 조항 번호
            no = line.split("(")[0]
            # 괄호 안 = 제목
            title = line.split("(")[1].split(")")[0]
            # 목록에 새 조항 넣기
            articles.append({"no": no, "title": title, "text": line})
        # 빈 줄이 아니면 마지막 조항에 이어 붙이기
        elif line != "":
            articles[-1]["text"] += "\n" + line
    # 조항 목록 돌려주기
    return articles

# 3) 필요 없는 표시 지우기
def clean_text(text):
    # <개정 ...>, <신설 ...> 지우기
    text = re.sub("<.*?>", "", text)
    # [전문개정 ...], [본조신설 ...] 지우기
    text = re.sub(r"\[.*?\]", "", text)
    # 앞뒤 빈칸을 떼고 돌려주기
    return text.strip()

# 4) 조항을 ①②③으로 나누기
def split_part(text):
    # 조각을 담을 빈 목록
    parts = []
    # 한 줄씩 보기
    for line in text.split("\n"):
        # 첫 줄이거나 ①②③으로 시작하면 새 조각
        if parts == [] or re.match("[①-⑮]", line):
            parts.append(line)
        # 아니면 마지막 조각에 이어 붙이기
        else:
            parts[-1] += "\n" + line
    # 조각 목록 돌려주기
    return parts

# 5) 법령 하나를 조각 목록으로 만들기
def split_doc(file_name):
    # 파일을 줄 목록으로 읽기
    lines = read_doc(file_name)
    # 조각을 담을 빈 목록
    chunks = []
    # 조항을 하나씩 보기
    for article in split_article(lines):
        # 조항 글에서 개정 표시 지우기
        text = clean_text(article["text"])
        # 조각 앞에 붙일 이름 만들기 (법 이름 + 조항 번호 + 제목)
        head = lines[0] + " " + article["no"] + "(" + article["title"] + ") "
        # 조각 번호는 1부터
        part_no = 1
        # ①②③ 조각을 하나씩 보기
        for part in split_part(text):
            # 250자가 넘으면 더 작게 자르기
            for piece in splitter.split_text(part):
                # 조각에 이름표를 붙여 담기
                chunks.append({
                    "law_name": lines[0],       # 법 이름
                    "law_date": lines[1],       # 시행일
                    "no": article["no"],        # 조항 번호
                    "title": article["title"],  # 조항 제목
                    "part_no": part_no,         # 몇 번째 조각
                    "content": head+piece,           # 조각 글
                    "full_text": text,          # 조항 전체 글
                })
                # 다음 조각 번호
                part_no += 1
    # 조각 목록 돌려주기
    return chunks

# 6) 이 파일을 실행하면 결과 보기
if __name__ == "__main__":
    # 법령을 조각으로 나누기
    chunks = split_doc("refund_law.txt")
    # 조각 개수 보기
    print(len(chunks))
    # 제2조의2 조각 4개 보기
    for chunk in chunks[12:16]:
        print(chunk["no"], chunk["part_no"], chunk["content"][:50])
