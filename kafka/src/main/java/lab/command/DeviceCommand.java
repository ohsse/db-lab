// kafka/src/main/java/lab/command/DeviceCommand.java
package lab.command;

/**
 * 설비 제어 명령.
 *
 * @param eventId 명령을 만든 쪽이 붙인 고유 번호. 재전달돼도 같다. 멱등 처리의 열쇠다
 * @param seq     설비별 순번. 이번 실습에서는 로그에만 쓴다
 * @param type    SET(절대값으로 맞춘다) · ADJUST(지금 값에 더한다)
 */
record DeviceCommand(String eventId, String deviceId, long seq, Type type, int value) {
    enum Type { SET, ADJUST }
}
